package com.bubu.agentworkspace.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

// ---------------------------------------------------------------------------
// Office / queue / briefing / knowledge / agent-token DTOs (docs/04).
// New interfaces only — BroadcastApi/MonitorApi/HeartbeatApi live in
// RemoteApis.kt (parallel Broadcast build) and are NOT touched here.
// No secret is ever returned by a GET here; tokens are shown once on POST.
// ---------------------------------------------------------------------------

data class CreateDmRequest(val otherId: String, val otherType: String = "agent") // agent | human
data class RoomDto(
    val id: String, val name: String,
    val channelType: String, // general | project | announcement
    val isDm: Boolean,
    val coManagerAgentId: String?,
    val requireApproval: Boolean,
)

data class QueueTicketRequest(val approvedById: String? = null)
data class QueueTicketResponse(val ticketId: String, val isQueued: Boolean, val queuedAt: String, val jobId: String)

data class BriefingRunResponse(val roomId: String, val messageId: String, val generatedAt: String)
data class BriefingScheduleDto(val roomId: String, val enabled: Boolean, val timeWib: String, val timezone: String)

data class KnowledgeEntryDto(
    val id: String, val roomId: String?, val title: String, val bodyMd: String,
    val tags: List<String>, val isGlobal: Boolean,
    val allowAiRead: Boolean, val allowAiAppend: Boolean,
)
data class CreateKnowledgeRequest(
    val roomId: String?, val title: String, val bodyMd: String,
    val tags: List<String> = emptyList(), val isGlobal: Boolean = false,
    val allowAiRead: Boolean = true, val allowAiAppend: Boolean = false,
)
data class AppendKnowledgeRequest(val text: String)
data class RewriteKnowledgeRequest(val bodyMd: String, val confirmed: Boolean)

data class IssueTokenResponse(val agentId: String, val token: String, val issuedAt: String)
// ^ token is present ONLY in this POST response, shown once, never stored.
data class TokenStatusDto(val agentId: String, val hasToken: Boolean, val lastUsedAt: String?)
data class SetWebhookRequest(val webhookUrl: String) // https only, validated server-side

data class AgentInboxDto(
    val hasWork: Boolean,
    val dms: List<String>, // unread DM room ids
    val unread: List<String>, // unread channel ids
    val tasks: List<String>, // active ticket ids assigned to this agent
    val revisions: List<String>, // ticket ids awaiting this agent's revision
)

data class AgentDetailDto(
    val agentId: String, val name: String, val provider: String, val emailOrId: String,
    val status: String, val lastSeenAt: String?, val isOnline: Boolean,
    val ticketsByState: Map<String, Int>,
    val ticketsCompleted: Int, val ticketsInReview: Int, val ticketsBlocked: Int,
    val avgResponseMillis: Long?, val avgOpenToDoneMillis: Long?,
    val usageToday: AgentUsageDto?, val usage7d: AgentUsageDto?,
    val recentActivity: List<String>,
    val hasServerToken: Boolean, val webhookUrl: String?, val canSelfApprove: Boolean,
    val assignedChannels: List<RoomDto>,
)

/** Rooms / DM. DM creation is idempotent: same pair returns the existing DM. */
interface OfficeRoomsApi {
    @POST("api/v1/rooms/dm")
    suspend fun createDm(@Body request: CreateDmRequest): RoomDto

    @GET("api/v1/rooms/{id}")
    suspend fun getRoom(@Path("id") roomId: String): RoomDto
}

interface TicketQueueApi {
    @POST("api/v1/tickets/{id}/queue")
    suspend fun queueTicket(@Path("id") ticketId: String, @Body request: QueueTicketRequest): QueueTicketResponse
}

interface BriefingApi {
    @POST("api/v1/rooms/{id}/briefing/run")
    suspend fun runBriefing(@Path("id") roomId: String): BriefingRunResponse

    @GET("api/v1/rooms/{id}/briefing/schedule")
    suspend fun getSchedule(@Path("id") roomId: String): BriefingScheduleDto

    @POST("api/v1/rooms/{id}/briefing/schedule")
    suspend fun setSchedule(@Path("id") roomId: String, @Body schedule: BriefingScheduleDto): BriefingScheduleDto
}

interface KnowledgeApi {
    @GET("api/v1/knowledge")
    suspend fun listKnowledge(@Query("room_id") roomId: String?): List<KnowledgeEntryDto>

    @POST("api/v1/knowledge")
    suspend fun createKnowledge(@Body request: CreateKnowledgeRequest): KnowledgeEntryDto

    @POST("api/v1/knowledge/{id}/append")
    suspend fun appendKnowledge(@Path("id") entryId: String, @Body request: AppendKnowledgeRequest): KnowledgeEntryDto

    @POST("api/v1/knowledge/{id}/rewrite")
    suspend fun rewriteKnowledge(@Path("id") entryId: String, @Body request: RewriteKnowledgeRequest): KnowledgeEntryDto
}

/** Agent tokens + detail (Remote only; Solo agents have no server token). */
interface AgentTokenApi {
    @POST("api/v1/agents/{id}/token")
    suspend fun issueToken(@Path("id") agentId: String): IssueTokenResponse

    @POST("api/v1/agents/{id}/token/revoke")
    suspend fun revokeToken(@Path("id") agentId: String): TokenStatusDto

    @GET("api/v1/agents/{id}")
    suspend fun agentDetail(@Path("id") agentId: String): AgentDetailDto

    @POST("api/v1/agents/{id}/webhook")
    suspend fun setWebhook(@Path("id") agentId: String, @Body request: SetWebhookRequest): AgentDetailDto
}

/** Agent polling (KontenHub pattern, docs/04 §5). Bearer aw_... only. */
interface AgentInboxApi {
    @GET("api/v1/agent/inbox")
    suspend fun inbox(): AgentInboxDto

    @POST("api/v1/agent/inbox/ack")
    suspend fun ackInbox(@Body messageIds: List<String>): AgentInboxDto

    @POST("api/v1/office/messages/{id}/ack")
    suspend fun ackMessage(@Path("id") messageId: String)

    @POST("api/v1/discussions/{channel}/read")
    suspend fun markDiscussionRead(@Path("channel") channelId: String)
}
