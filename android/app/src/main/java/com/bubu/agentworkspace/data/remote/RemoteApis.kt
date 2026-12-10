package com.bubu.agentworkspace.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

// ---------------------------------------------------------------------------
// DTOs — counts and ids only. No message text is ever sent to /usage,
// and no API key is ever sent in a heartbeat body.
// ---------------------------------------------------------------------------

data class BroadcastRequest(val roomId: String, val body: String, val agentIds: List<String>)
data class BroadcastRecipientDto(val agentId: String, val status: String, val error: String?, val deliveredAt: String?)
data class BroadcastResponse(val id: String, val roomId: String, val recipients: List<BroadcastRecipientDto>)

data class AgentUsageDto(
    val agentId: String, val day: String,
    val messagesSent: Long, val messagesReceived: Long,
    val tokensIn: Long, val tokensOut: Long,
    val apiCalls: Long, val errors: Long,
    val avgResponseMillis: Long,
)
data class RoomMonitorDto(
    val roomId: String, val rangeDays: Int,
    val totalTokens: Long, val totalMessages: Long, val totalErrors: Long,
    val agents: List<AgentUsageDto>,
)

data class HeartbeatRequest(val agentId: String)
data class HeartbeatResponse(val agentId: String, val status: String, val lastSeenAt: String)

/** Remote Mode: FastAPI. Auth is a Bearer token (server-issued, per agent/human). */
interface BroadcastApi {
    @POST("api/v1/broadcasts")
    suspend fun createBroadcast(@Body request: BroadcastRequest): BroadcastResponse
}

interface MonitorApi {
    @GET("api/v1/agents/{id}/usage")
    suspend fun agentUsage(
        @Path("id") agentId: String,
        @Query("range_days") rangeDays: Int = 7,
    ): AgentUsageDto

    @GET("api/v1/rooms/{id}/monitor")
    suspend fun roomMonitor(
        @Path("id") roomId: String,
        @Query("range_days") rangeDays: Int = 7,
    ): RoomMonitorDto
}

interface HeartbeatApi {
    @POST("api/v1/agents/{id}/heartbeat")
    suspend fun heartbeat(@Path("id") agentId: String, @Body request: HeartbeatRequest): HeartbeatResponse
}
