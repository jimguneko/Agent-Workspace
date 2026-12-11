package com.bubu.agentworkspace.ui.office

import com.bubu.agentworkspace.ui.settings.AppLanguage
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Shared Knowledge UI state (v1.2 item 3). Entries are room entries for
 * the selected channel plus global entries. Create / append / rewrite /
 * undo all go through KnowledgeUseCase guards; every write is audited
 * by entry ID only, never the text.
 */
data class KnowledgeUiState(
    val entries: List<KnowledgeEntryEntity> = emptyList(),
    val error: String? = null,
    val notice: String? = null,
)

@HiltViewModel
class KnowledgeViewModel @Inject constructor(
    private val knowledgeDao: KnowledgeDao,
    private val auditLogger: AuditLogger,
) : ViewModel() {

    // Pure logic, no deps — built directly (Dagger ignores Kotlin
    // default constructor params, so this must not be a ctor param).
    private val knowledgeUseCase = KnowledgeUseCase()

    private val _state = MutableStateFlow(KnowledgeUiState())
    val state: StateFlow<KnowledgeUiState> = _state.asStateFlow()

    private var roomId: String? = null
    private var actorId: String = "owner"

    fun load(roomId: String?, actorId: String = "owner") {
        this.roomId = roomId
        this.actorId = actorId
        viewModelScope.launch {
            combine(
                knowledgeDao.forRoom(roomId ?: ""),
                knowledgeDao.global(),
            ) { roomEntries, globalEntries ->
                (roomEntries + globalEntries)
                    .distinctBy { it.id }
                    .sortedByDescending { it.updatedAtMillis }
            }.collect { entries ->
                _state.value = _state.value.copy(entries = entries)
            }
        }
    }

    fun create(title: String, bodyMd: String, isGlobal: Boolean, allowAiAppend: Boolean) {
        val t = title.trim()
        val b = bodyMd.trim()
        if (t.isEmpty() || b.isEmpty()) {
            _state.value = _state.value.copy(error = AppLanguage.t("Judul dan isi wajib diisi", "Title and body are required"))
            return
        }
        viewModelScope.launch {
            val entry = KnowledgeEntryEntity(
                id = UUID.randomUUID().toString(),
                roomId = if (isGlobal) null else roomId,
                title = t,
                bodyMd = b,
                isGlobal = isGlobal,
                allowAiRead = true,
                allowAiAppend = allowAiAppend,
                createdById = actorId,
                updatedAtMillis = System.currentTimeMillis(),
            )
            knowledgeDao.insert(entry)
            auditLogger.log("knowledge.created", actorId, entry.id, "knowledge", if (isGlobal) "global" else "room")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Entri pengetahuan dibuat", "Knowledge entry created"))
        }
    }

    /** AI-style append, guarded by allowAiAppend (docs/04 §4). */
    fun append(entry: KnowledgeEntryEntity, text: String) {
        viewModelScope.launch {
            when (val result = knowledgeUseCase.aiAppend(entry.toDomain(), text, System.currentTimeMillis())) {
                is KnowledgeUseCase.AppendResult.Denied -> {
                    _state.value = _state.value.copy(error = result.reason)
                }
                is KnowledgeUseCase.AppendResult.Appended -> {
                    val updated = entry.copy(
                        bodyMd = result.entry.bodyMd,
                        updatedAtMillis = result.entry.updatedAtMillis,
                    )
                    knowledgeDao.update(updated)
                    auditLogger.log("knowledge.appended", actorId, entry.id, "knowledge", "")
                    _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Ditambahkan ke ${entry.title}", "Appended to ${entry.title}"))
                }
            }
        }
    }

    /** Human rewrite: needs confirmation from the UI dialog; keeps previousBodyMd for Undo. */
    fun rewrite(entry: KnowledgeEntryEntity, newBodyMd: String, confirmed: Boolean) {
        viewModelScope.launch {
            when (val result = knowledgeUseCase.humanRewrite(entry.toDomain(), newBodyMd, confirmed, System.currentTimeMillis())) {
                is KnowledgeUseCase.RewriteResult.Denied -> {
                    _state.value = _state.value.copy(error = result.reason)
                }
                is KnowledgeUseCase.RewriteResult.Rewritten -> {
                    val updated = entry.copy(
                        bodyMd = result.entry.bodyMd,
                        previousBodyMd = result.entry.previousBodyMd,
                        updatedAtMillis = result.entry.updatedAtMillis,
                    )
                    knowledgeDao.update(updated)
                    auditLogger.log("knowledge.rewritten", actorId, entry.id, "knowledge", "")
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
            auditLogger.log("knowledge.undo", actorId, entry.id, "knowledge", "")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Penulisan ulang ${entry.title} dibatalkan", "Undid rewrite of ${entry.title}"))
        }
    }

    fun delete(entry: KnowledgeEntryEntity) {
        viewModelScope.launch {
            knowledgeDao.delete(entry.id)
            auditLogger.log("knowledge.deleted", actorId, entry.id, "knowledge", "")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("${entry.title} dihapus", "Deleted ${entry.title}"))
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(error = null, notice = null)
    }
}
