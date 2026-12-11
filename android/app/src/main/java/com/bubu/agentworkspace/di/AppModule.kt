package com.bubu.agentworkspace.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.bubu.agentworkspace.ai.adapter.AgentAdapter
import com.bubu.agentworkspace.ai.adapter.UsageRecorder
import com.bubu.agentworkspace.data.local.AppDatabase
import com.bubu.agentworkspace.data.local.RoomUsageRecorder
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.AgentSettingsDao
import com.bubu.agentworkspace.data.local.dao.AgentUsageDao
import com.bubu.agentworkspace.data.local.dao.BriefingScheduleDao
import com.bubu.agentworkspace.data.local.dao.BroadcastDao
import com.bubu.agentworkspace.data.local.dao.JobQueueDao
import com.bubu.agentworkspace.data.local.dao.KnowledgeDao
import com.bubu.agentworkspace.data.local.dao.MessageDao
import com.bubu.agentworkspace.data.local.dao.RoomDao
import com.bubu.agentworkspace.data.local.dao.TicketApproverDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.dao.UserDao
import com.bubu.agentworkspace.domain.usecase.BroadcastUseCase
import com.bubu.agentworkspace.domain.usecase.KeepAliveUseCase
import com.bubu.agentworkspace.domain.usecase.MonitorUseCase
import com.bubu.agentworkspace.security.ApiKeyStore
import com.bubu.agentworkspace.service.JobRunner
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.appSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "app_settings")

/** Per-agent adapter registry (Solo mode). One isolated adapter instance per agent id; empty until an agent is registered + its API key is loaded from Keystore. */
@Singleton
class AdapterRegistry {
    val adapters: MutableMap<String, AgentAdapter> = mutableMapOf()

    /** Register (or replace) the adapter for one agent. */
    fun register(adapter: AgentAdapter) {
        adapters[adapter.agentId] = adapter
    }

    /** Remove the adapter for one agent. No-op when absent. */
    fun unregister(agentId: String) {
        adapters.remove(agentId)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DATABASE_NAME)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()

    @Provides fun provideAgentDao(db: AppDatabase): AgentDao = db.agentDao()
    @Provides fun provideRoomDao(db: AppDatabase): RoomDao = db.roomDao()
    @Provides fun provideUserDao(db: AppDatabase): UserDao = db.userDao()
    @Provides fun provideBroadcastDao(db: AppDatabase): BroadcastDao = db.broadcastDao()
    @Provides fun provideAgentUsageDao(db: AppDatabase): AgentUsageDao = db.agentUsageDao()
    @Provides fun provideAgentSettingsDao(db: AppDatabase): AgentSettingsDao = db.agentSettingsDao()
    @Provides fun provideMessageDao(db: AppDatabase): MessageDao = db.messageDao()
    @Provides fun provideTicketDao(db: AppDatabase): TicketDao = db.ticketDao()
    @Provides fun provideTicketApproverDao(db: AppDatabase): TicketApproverDao = db.ticketApproverDao()
    @Provides fun provideJobQueueDao(db: AppDatabase): JobQueueDao = db.jobQueueDao()
    @Provides fun provideKnowledgeDao(db: AppDatabase): KnowledgeDao = db.knowledgeDao()
    @Provides fun provideBriefingScheduleDao(db: AppDatabase): BriefingScheduleDao = db.briefingScheduleDao()

    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.appSettingsDataStore

    /** Global keep-alive settings live in DataStore (default OFF). */
    @Provides
    @Singleton
    fun provideKeepAliveGlobalStore(dataStore: DataStore<Preferences>): KeepAliveUseCase.KeepAliveGlobalStore =
        object : KeepAliveUseCase.KeepAliveGlobalStore {
            private val enabledKey = booleanPreferencesKey("keep_alive_global_enabled")
            private val intervalKey = intPreferencesKey("keep_alive_global_interval_minutes")
            override val globalEnabled: Flow<Boolean> = dataStore.data.map { it[enabledKey] ?: false }
            override val globalIntervalMinutes: Flow<Int> = dataStore.data.map { it[intervalKey] ?: 0 }
            override suspend fun setGlobal(enabled: Boolean, intervalMinutes: Int) {
                dataStore.edit {
                    it[enabledKey] = enabled
                    it[intervalKey] = if (enabled) intervalMinutes else 0
                }
            }
        }

    @Provides
    @Singleton
    fun provideKeepAliveUseCase(
        settingsDao: AgentSettingsDao,
        globalStore: KeepAliveUseCase.KeepAliveGlobalStore,
    ): KeepAliveUseCase = KeepAliveUseCase(settingsDao, globalStore)

    @Provides
    @Singleton
    fun provideMonitorUseCase(usageDao: AgentUsageDao): MonitorUseCase = MonitorUseCase(usageDao)

    @Provides
    @Singleton
    fun provideUsageRecorder(usageDao: AgentUsageDao): UsageRecorder = RoomUsageRecorder(usageDao)

    @Provides
    @Singleton
    fun provideAdapterRegistry(): AdapterRegistry = AdapterRegistry()

    /** API keys live in the Android Keystore (AES/GCM), never in Room. */
    @Provides
    @Singleton
    fun provideApiKeyStore(@ApplicationContext context: Context): ApiKeyStore =
        ApiKeyStore(context)

    @Provides
    @Singleton
    fun provideBroadcastUseCase(
        broadcastDao: BroadcastDao,
        usageRecorder: UsageRecorder,
        registry: AdapterRegistry,
    ): BroadcastUseCase = BroadcastUseCase(
        broadcastDao = broadcastDao,
        usageRecorder = usageRecorder,
        adapterFor = { agentId -> registry.adapters[agentId] },
    )

    /**
     * Queue job runner (Solo). Fail-closed placeholder: no per-agent adapter
     * dispatch is plugged in yet (same as the backend `_deliver_placeholder`),
     * so a queued job reports "no_adapter", retries, then blocks the ticket —
     * it never silently succeeds without doing the work.
     */
    @Provides
    @Singleton
    fun provideJobRunner(): JobRunner = JobRunner { _ -> "no_adapter" }
}
