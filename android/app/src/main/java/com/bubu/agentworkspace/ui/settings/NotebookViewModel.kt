package com.bubu.agentworkspace.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.data.local.dao.KnowledgeDao
import com.bubu.agentworkspace.data.local.entity.KnowledgeEntryEntity
import com.bubu.agentworkspace.domain.usecase.AuditLogger
import com.bubu.agentworkspace.domain.usecase.KnowledgeUseCase
import com.bubu.agentworkspace.domain.usecase.toDomain
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Global Notebook (v1.2, Group C item 8; docs/04 §4).
 *
 * This is the user-facing Global Notebook: it lists ONLY global
 * entries (`roomId == null`, `isGlobal == true`) — the same rows the
 * Office Knowledge tab also shows mixed with room entries. Entries
 * are rendered as Markdown ([MarkdownText]) and are injected into
 * adapter prompts by PromptBuilder (verified: `PromptBuilder.build`
 * loads `KnowledgeDao.globalOnce()` on every dispatch — see docs/13).
 *
 * Writes reuse the Group A guards: AI append only when
 * `allowAiAppend` is true, human rewrite needs confirmation in the
 * UI and keeps `previousBodyMd` for Undo. Every write is audited
 * by entry ID only, never the text.
 */
data class NotebookUiState(
    val entries: List<KnowledgeEntryEntity> = emptyList(),
    val error: String? = null,
    val notice: String? = null,
    /** Default AI-append flag for entries created here (Settings pref). */
    val defaultAllowAiAppend: Boolean = false,
)

@HiltViewModel
class NotebookViewModel @Inject constructor(
    private val knowledgeDao: KnowledgeDao,
    private val auditLogger: AuditLogger,
    private val dataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
) : ViewModel() {

    private val knowledgeUseCase = KnowledgeUseCase()

    private val _state = MutableStateFlow(NotebookUiState())
    val state: StateFlow<NotebookUiState> = _state.asStateFlow()

    private var actorId: String = "owner"

    fun load(actorId: String = "owner") {
        this.actorId = actorId
        viewModelScope.launch {
            val defaultAppend = LanguageSettings.notebookAiAppendDefaultFlow(dataStore).first()
            _state.value = _state.value.copy(defaultAllowAiAppend = defaultAppend)
            knowledgeDao.global().collect { entries ->
                _state.value = _state.value.copy(entries = entries)
            }
        }
    }

    fun create(title: String, bodyMd: String, allowAiAppend: Boolean? = null) {
        val t = title.trim()
        val b = bodyMd.trim()
        if (t.isEmpty() || b.isEmpty()) {
            _state.value = _state.value.copy(error = AppLanguage.t("Judul dan isi wajib diisi", "Title and body are required"))
            return
        }
        viewModelScope.launch {
            val entry = KnowledgeEntryEntity(
                id = UUID.randomUUID().toString(),
                roomId = null,
                title = t,
                bodyMd = b,
                isGlobal = true,
                allowAiRead = true,
                allowAiAppend = allowAiAppend ?: _state.value.defaultAllowAiAppend,
                createdById = actorId,
                updatedAtMillis = System.currentTimeMillis(),
            )
            knowledgeDao.insert(entry)
            auditLogger.log("knowledge.created", actorId, entry.id, "knowledge", "global-notebook")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Entri notebook dibuat", "Notebook entry created"))
        }
    }

    /** AI-style append, guarded by allowAiAppend (docs/04 §4). */
    fun append(entry: KnowledgeEntryEntity, text: String) {
        viewModelScope.launch {
            when (val result = knowledgeUseCase.aiAppend(entry.toDomain(), text, System.currentTimeMillis())) {
                is KnowledgeUseCase.AppendResult.Denied ->
                    _state.value = _state.value.copy(error = result.reason)
                is KnowledgeUseCase.AppendResult.Appended -> {
                    knowledgeDao.update(
                        entry.copy(bodyMd = result.entry.bodyMd, updatedAtMillis = result.entry.updatedAtMillis),
                    )
                    auditLogger.log("knowledge.appended", actorId, entry.id, "knowledge", "global-notebook")
                    _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Ditambahkan ke ${entry.title}", "Appended to ${entry.title}"))
                }
            }
        }
    }

    /** Human rewrite: needs confirmation from the UI dialog; keeps previousBodyMd for Undo. */
    fun rewrite(entry: KnowledgeEntryEntity, newBodyMd: String, confirmed: Boolean) {
        viewModelScope.launch {
            when (val result = knowledgeUseCase.humanRewrite(entry.toDomain(), newBodyMd, confirmed, System.currentTimeMillis())) {
                is KnowledgeUseCase.RewriteResult.Denied ->
                    _state.value = _state.value.copy(error = result.reason)
                is KnowledgeUseCase.RewriteResult.Rewritten -> {
                    knowledgeDao.update(
                        entry.copy(
                            bodyMd = result.entry.bodyMd,
                            previousBodyMd = result.entry.previousBodyMd,
                            updatedAtMillis = result.entry.updatedAtMillis,
                        ),
                    )
                    auditLogger.log("knowledge.rewritten", actorId, entry.id, "knowledge", "global-notebook")
                    _state.value = _state.value.copy(error = null, notice = AppLanguage.t("${entry.title} ditulis ulang (Undo tersedia)", "Rewrote ${entry.title} (Undo available)"))
                }
            }
        }
    }

    fun undoRewrite(entry: KnowledgeEntryEntity) {
        viewModelScope.launch {
            val restored = knowledgeUseCase.undoRewrite(entry.toDomain(), System.currentTimeMillis()) ?: run {
                _state.value = _state.value.copy(error = AppLanguage.t("Tidak ada yang bisa di-undo untuk ${entry.title}", "Nothing to undo for ${entry.title}"))
                return@launch
            }
            knowledgeDao.update(entry.copy(bodyMd = restored.bodyMd, previousBodyMd = null, updatedAtMillis = restored.updatedAtMillis))
            auditLogger.log("knowledge.undo", actorId, entry.id, "knowledge", "global-notebook")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Penulisan ulang ${entry.title} dibatalkan", "Undid rewrite of ${entry.title}"))
        }
    }

    fun delete(entry: KnowledgeEntryEntity) {
        viewModelScope.launch {
            knowledgeDao.delete(entry.id)
            auditLogger.log("knowledge.deleted", actorId, entry.id, "knowledge", "global-notebook")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("${entry.title} dihapus", "Deleted ${entry.title}"))
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(error = null, notice = null)
    }
}
