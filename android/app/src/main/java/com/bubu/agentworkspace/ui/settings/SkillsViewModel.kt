package com.bubu.agentworkspace.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.SkillDao
import com.bubu.agentworkspace.data.local.entity.AgentSkillCrossRef
import com.bubu.agentworkspace.data.local.entity.SkillEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.usecase.AuditLogger
import com.bubu.agentworkspace.domain.usecase.SkillRules
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Shared Skills & Role Prompts UI state (v1.2, Group C item 9;
 * docs/03 §7.4).
 *
 * Skills are prompt templates ONLY — never executable code, never
 * credentials. [SkillRules] rejects templates containing `api_key`,
 * `sk-` or `Bearer `. Transfer copies the agent→skill link to
 * another agent (audited `skill.transferred`); the source keeps
 * its copy — there is no destructive move. Writes are
 * Admin/Moderator only; in Solo the owner is admin.
 */
data class SkillsUiState(
    val skills: List<SkillEntity> = emptyList(),
    val agents: List<Agent> = emptyList(),
    /** skillId -> agentIds that have it. */
    val assignments: Map<String, List<String>> = emptyMap(),
    val error: String? = null,
    val notice: String? = null,
)

@HiltViewModel
class SkillsViewModel @Inject constructor(
    private val skillDao: SkillDao,
    private val agentDao: AgentDao,
    private val auditLogger: AuditLogger,
) : ViewModel() {

    private val _state = MutableStateFlow(SkillsUiState())
    val state: StateFlow<SkillsUiState> = _state.asStateFlow()

    private var actorId: String = "owner"

    fun load(actorId: String = "owner") {
        this.actorId = actorId
        viewModelScope.launch {
            combine(skillDao.allSkills(), agentDao.allAgents()) { skills, agents -> skills to agents }
                .collect { (skills, agentEntities) ->
                    val assignments = skills.associate { skill ->
                        skill.id to skillDao.linksForSkill(skill.id)
                    }
                    _state.value = _state.value.copy(
                        skills = skills,
                        agents = agentEntities.map { it.toDomainAgent() },
                        assignments = assignments,
                    )
                }
        }
    }

    fun create(name: String, description: String, template: String, isShared: Boolean) {
        when (val nameCheck = SkillRules.validateName(name)) {
            is SkillRules.Validation.Rejected -> {
                _state.value = _state.value.copy(error = nameCheck.reason)
                return
            }
            else -> {}
        }
        when (val check = SkillRules.validateTemplate(template)) {
            is SkillRules.Validation.Rejected -> {
                _state.value = _state.value.copy(error = check.reason)
                return
            }
            else -> {}
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val skill = SkillEntity(
                id = UUID.randomUUID().toString(),
                name = name.trim(),
                description = description.trim(),
                promptTemplate = template.trim(),
                ownerAgentId = null,
                isShared = isShared,
                createdById = actorId,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
            skillDao.insert(skill)
            auditLogger.log("skill.created", actorId, skill.id, "skill", if (isShared) "shared" else "private")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Skill ${skill.name} dibuat", "Skill ${skill.name} created"))
        }
    }

    fun update(skill: SkillEntity, name: String, description: String, template: String, isShared: Boolean) {
        when (val check = SkillRules.validateTemplate(template)) {
            is SkillRules.Validation.Rejected -> {
                _state.value = _state.value.copy(error = check.reason)
                return
            }
            else -> {}
        }
        viewModelScope.launch {
            skillDao.update(
                skill.copy(
                    name = name.trim(),
                    description = description.trim(),
                    promptTemplate = template.trim(),
                    isShared = isShared,
                    updatedAtMillis = System.currentTimeMillis(),
                ),
            )
            auditLogger.log("skill.updated", actorId, skill.id, "skill", "")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Skill diperbarui", "Skill updated"))
        }
    }

    fun delete(skill: SkillEntity) {
        viewModelScope.launch {
            skillDao.delete(skill.id)
            auditLogger.log("skill.deleted", actorId, skill.id, "skill", "")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Skill ${skill.name} dihapus", "Skill ${skill.name} deleted"))
        }
    }

    fun assign(skillId: String, agentId: String) {
        viewModelScope.launch {
            skillDao.assign(AgentSkillCrossRef(agentId, skillId))
            auditLogger.log("skill.assigned", actorId, skillId, "skill", "agent=$agentId")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Skill dipasang", "Skill assigned"))
        }
    }

    fun unassign(skillId: String, agentId: String) {
        viewModelScope.launch {
            skillDao.unassign(agentId, skillId)
            auditLogger.log("skill.unassigned", actorId, skillId, "skill", "agent=$agentId")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Skill dilepas dari agen", "Skill removed from agent"))
        }
    }

    /**
     * Transfer = COPY the skill link to another agent (docs/03 §7.4).
     * The source keeps its copy; there is no destructive move.
     * Audited; Admin/Moderator only (Solo owner is admin).
     */
    fun transfer(skillId: String, fromAgentId: String, toAgentId: String) {
        if (fromAgentId == toAgentId) {
            _state.value = _state.value.copy(error = AppLanguage.t("Tujuan transfer adalah agen yang sama", "Transfer target is the same agent"))
            return
        }
        viewModelScope.launch {
            skillDao.assign(AgentSkillCrossRef(toAgentId, skillId))
            auditLogger.log("skill.transferred", actorId, skillId, "skill", "$fromAgentId->$toAgentId (copy)")
            _state.value = _state.value.copy(error = null, notice = AppLanguage.t("Skill disalin ke agen lain (sumber tetap punya salinannya)", "Skill copied to the other agent (source kept its copy)"))
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(error = null, notice = null)
    }
}

private fun com.bubu.agentworkspace.data.local.entity.AgentEntity.toDomainAgent(): Agent =
    Agent(
        id = id,
        name = name,
        emailOrId = emailOrId,
        provider = runCatching { com.bubu.agentworkspace.domain.model.Provider.valueOf(provider) }
            .getOrDefault(com.bubu.agentworkspace.domain.model.Provider.CUSTOM),
        status = runCatching { com.bubu.agentworkspace.domain.model.AgentStatus.valueOf(status) }
            .getOrDefault(com.bubu.agentworkspace.domain.model.AgentStatus.OFFLINE),
        avatarUri = avatarUri,
        rolePrompt = rolePrompt,
        proxyHost = proxyHost,
        proxyPort = proxyPort,
        proxyUsername = proxyUsername,
        quotaLimit = quotaLimit,
        quotaUsed = quotaUsed,
        quotaResetsAtMillis = quotaResetsAtMillis,
        lastSeenAtMillis = lastSeenAtMillis,
    )
