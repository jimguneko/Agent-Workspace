package com.bubu.agentworkspace.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.AgentSettingsDao
import com.bubu.agentworkspace.data.local.dao.AgentUsageDao
import com.bubu.agentworkspace.data.local.dao.AuditLogDao
import com.bubu.agentworkspace.data.local.dao.BriefingScheduleDao
import com.bubu.agentworkspace.data.local.dao.BroadcastDao
import com.bubu.agentworkspace.data.local.dao.CollaborationDao
import com.bubu.agentworkspace.data.local.dao.JobQueueDao
import com.bubu.agentworkspace.data.local.dao.KnowledgeDao
import com.bubu.agentworkspace.data.local.dao.MessageDao
import com.bubu.agentworkspace.data.local.dao.PollDao
import com.bubu.agentworkspace.data.local.dao.RoomDao
import com.bubu.agentworkspace.data.local.dao.TicketApproverDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.dao.UserDao
import com.bubu.agentworkspace.data.local.entity.AgentEntity
import com.bubu.agentworkspace.data.local.entity.AgentSettingsEntity
import com.bubu.agentworkspace.data.local.entity.AgentUsageEntity
import com.bubu.agentworkspace.data.local.entity.AuditLogEntity
import com.bubu.agentworkspace.data.local.entity.BriefingScheduleEntity
import com.bubu.agentworkspace.data.local.entity.BroadcastEntity
import com.bubu.agentworkspace.data.local.entity.BroadcastRecipientEntity
import com.bubu.agentworkspace.data.local.entity.CollaborationRunEntity
import com.bubu.agentworkspace.data.local.entity.CollaborationStepEntity
import com.bubu.agentworkspace.data.local.entity.JobQueueEntity
import com.bubu.agentworkspace.data.local.entity.KnowledgeEntryEntity
import com.bubu.agentworkspace.data.local.entity.MessageAckEntity
import com.bubu.agentworkspace.data.local.entity.MessageEntity
import com.bubu.agentworkspace.data.local.entity.PollEntity
import com.bubu.agentworkspace.data.local.entity.PollVoteEntity
import com.bubu.agentworkspace.data.local.entity.RoomApproverEntity
import com.bubu.agentworkspace.data.local.entity.RoomEntity
import com.bubu.agentworkspace.data.local.entity.TicketApproverEntity
import com.bubu.agentworkspace.data.local.entity.TicketEntity
import com.bubu.agentworkspace.data.local.entity.UserEntity

/**
 * Solo-mode Room database.
 *
 * v1: Broadcast + Monitor + Keep-Alive baseline.
 * v2: Office / queue / briefing / knowledge tables (docs/04) + the
 *     channel / self-approve / webhook columns on rooms + agents.
 * v3: Solo audit log table (docs/13) + tickets.completedAtMillis
 *     (avg open→done stats). API keys are NOT stored here — they
 *     live in Android Keystore.
 * v4: Collaboration runs + steps (docs/13, Group B item 5).
 * v5: Polls + poll votes (docs/13, Group B item 11).
 *
 * The migration is explicit (no destructive fallback): user data must
 * survive an update, same as the APK signing key must survive (docs/06).
 */
@Database(
    entities = [
        AgentEntity::class,
        RoomEntity::class,
        UserEntity::class,
        BroadcastEntity::class,
        BroadcastRecipientEntity::class,
        AgentUsageEntity::class,
        AgentSettingsEntity::class,
        MessageEntity::class,
        TicketEntity::class,
        TicketApproverEntity::class,
        RoomApproverEntity::class,
        JobQueueEntity::class,
        KnowledgeEntryEntity::class,
        BriefingScheduleEntity::class,
        MessageAckEntity::class,
        AuditLogEntity::class,
        CollaborationRunEntity::class,
        CollaborationStepEntity::class,
        PollEntity::class,
        PollVoteEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun agentDao(): AgentDao
    abstract fun roomDao(): RoomDao
    abstract fun userDao(): UserDao
    abstract fun broadcastDao(): BroadcastDao
    abstract fun agentUsageDao(): AgentUsageDao
    abstract fun agentSettingsDao(): AgentSettingsDao
    abstract fun messageDao(): MessageDao
    abstract fun ticketDao(): TicketDao
    abstract fun ticketApproverDao(): TicketApproverDao
    abstract fun jobQueueDao(): JobQueueDao
    abstract fun knowledgeDao(): KnowledgeDao
    abstract fun briefingScheduleDao(): BriefingScheduleDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun collaborationDao(): CollaborationDao
    abstract fun pollDao(): PollDao

    companion object {
        const val DATABASE_NAME = "agent_workspace.db"

        /** v1 -> v2: Office tables + new columns. Column types/defaults mirror the entity definitions. */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // New columns on the v1 tables (all with defaults so existing rows survive).
                db.execSQL("ALTER TABLE rooms ADD COLUMN channelType TEXT NOT NULL DEFAULT 'GENERAL'")
                db.execSQL("ALTER TABLE rooms ADD COLUMN isDm INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rooms ADD COLUMN coManagerAgentId TEXT")
                db.execSQL("ALTER TABLE rooms ADD COLUMN briefingEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rooms ADD COLUMN briefingTimeWib TEXT NOT NULL DEFAULT '08:00'")
                db.execSQL("ALTER TABLE agents ADD COLUMN canSelfApprove INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE agents ADD COLUMN webhookUrl TEXT")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `messages` (" +
                        "`id` TEXT NOT NULL, `roomId` TEXT NOT NULL, `senderId` TEXT NOT NULL, " +
                        "`senderName` TEXT NOT NULL, `senderType` TEXT NOT NULL, `body` TEXT NOT NULL, " +
                        "`replyToId` TEXT, `mentionTargetIds` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`roomId`) REFERENCES `rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_roomId` ON `messages` (`roomId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_createdAtMillis` ON `messages` (`createdAtMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_replyToId` ON `messages` (`replyToId`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tickets` (" +
                        "`id` TEXT NOT NULL, `roomId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL, `state` TEXT NOT NULL, `assigneeId` TEXT, " +
                        "`assigneeType` TEXT, `createdById` TEXT NOT NULL, `isQueued` INTEGER NOT NULL, " +
                        "`queuedAtMillis` INTEGER, `createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`roomId`) REFERENCES `rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tickets_roomId` ON `tickets` (`roomId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tickets_state` ON `tickets` (`state`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tickets_assigneeId` ON `tickets` (`assigneeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tickets_isQueued` ON `tickets` (`isQueued`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ticket_approvers` (" +
                        "`ticketId` TEXT NOT NULL, `approverId` TEXT NOT NULL, " +
                        "`grantedById` TEXT NOT NULL, `grantedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`ticketId`, `approverId`), " +
                        "FOREIGN KEY(`ticketId`) REFERENCES `tickets`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ticket_approvers_approverId` ON `ticket_approvers` (`approverId`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `room_approvers` (" +
                        "`roomId` TEXT NOT NULL, `userOrAgentId` TEXT NOT NULL, `scope` TEXT NOT NULL, " +
                        "`grantedById` TEXT NOT NULL, `grantedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`roomId`, `userOrAgentId`), " +
                        "FOREIGN KEY(`roomId`) REFERENCES `rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `job_queue` (" +
                        "`id` TEXT NOT NULL, `ticketId` TEXT NOT NULL, `attempts` INTEGER NOT NULL, " +
                        "`maxAttempts` INTEGER NOT NULL, `status` TEXT NOT NULL, `nextRetryAtMillis` INTEGER, " +
                        "`lastError` TEXT, `createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`ticketId`) REFERENCES `tickets`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_job_queue_status` ON `job_queue` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_job_queue_createdAtMillis` ON `job_queue` (`createdAtMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_job_queue_nextRetryAtMillis` ON `job_queue` (`nextRetryAtMillis`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `knowledge_entries` (" +
                        "`id` TEXT NOT NULL, `roomId` TEXT, `title` TEXT NOT NULL, `bodyMd` TEXT NOT NULL, " +
                        "`tagsCsv` TEXT NOT NULL, `isGlobal` INTEGER NOT NULL, `allowAiRead` INTEGER NOT NULL, " +
                        "`allowAiAppend` INTEGER NOT NULL, `createdById` TEXT NOT NULL, " +
                        "`updatedAtMillis` INTEGER NOT NULL, `previousBodyMd` TEXT, PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_entries_roomId` ON `knowledge_entries` (`roomId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_entries_isGlobal` ON `knowledge_entries` (`isGlobal`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_entries_updatedAtMillis` ON `knowledge_entries` (`updatedAtMillis`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `briefing_schedules` (" +
                        "`roomId` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `timeWib` TEXT NOT NULL, " +
                        "`timezone` TEXT NOT NULL, `lastRunAtMillis` INTEGER, PRIMARY KEY(`roomId`), " +
                        "FOREIGN KEY(`roomId`) REFERENCES `rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `message_acks` (" +
                        "`messageId` TEXT NOT NULL, `ackerId` TEXT NOT NULL, `ackedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`messageId`, `ackerId`), " +
                        "FOREIGN KEY(`messageId`) REFERENCES `messages`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_acks_messageId` ON `message_acks` (`messageId`)")
            }
        }

        /** v2 -> v3: Solo audit log + tickets.completedAtMillis (docs/13). */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audit_logs` (" +
                        "`id` TEXT NOT NULL, `action` TEXT NOT NULL, `actorId` TEXT NOT NULL, " +
                        "`targetId` TEXT NOT NULL, `targetType` TEXT NOT NULL, " +
                        "`detail` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_targetId` ON `audit_logs` (`targetId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_actorId` ON `audit_logs` (`actorId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_createdAtMillis` ON `audit_logs` (`createdAtMillis`)")
                db.execSQL("ALTER TABLE tickets ADD COLUMN completedAtMillis INTEGER")
            }
        }

        /** v3 -> v4: collaboration runs + steps (docs/13, Group B item 5). */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `collaboration_runs` (" +
                        "`id` TEXT NOT NULL, `roomId` TEXT NOT NULL, `mode` TEXT NOT NULL, " +
                        "`commanderId` TEXT, `task` TEXT NOT NULL, `rounds` INTEGER NOT NULL, " +
                        "`maxRevisions` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                        "`summary` TEXT, `ticketId` TEXT, " +
                        "`createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`roomId`) REFERENCES `rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collaboration_runs_roomId` ON `collaboration_runs` (`roomId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collaboration_runs_createdAtMillis` ON `collaboration_runs` (`createdAtMillis`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `collaboration_steps` (" +
                        "`id` TEXT NOT NULL, `runId` TEXT NOT NULL, `agentId` TEXT NOT NULL, " +
                        "`agentName` TEXT NOT NULL, `label` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                        "`output` TEXT, `error` TEXT, " +
                        "`createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`runId`) REFERENCES `collaboration_runs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collaboration_steps_runId` ON `collaboration_steps` (`runId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collaboration_steps_createdAtMillis` ON `collaboration_steps` (`createdAtMillis`)")
            }
        }

        /** v4 -> v5: polls + poll votes (docs/13, Group B item 11). */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `polls` (" +
                        "`id` TEXT NOT NULL, `roomId` TEXT NOT NULL, `question` TEXT NOT NULL, " +
                        "`optionsJoined` TEXT NOT NULL, `createdById` TEXT NOT NULL, " +
                        "`closesAtMillis` INTEGER, `status` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`roomId`) REFERENCES `rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_polls_roomId` ON `polls` (`roomId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_polls_createdAtMillis` ON `polls` (`createdAtMillis`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `poll_votes` (" +
                        "`pollId` TEXT NOT NULL, `voterId` TEXT NOT NULL, `voterType` TEXT NOT NULL, " +
                        "`optionIndex` INTEGER NOT NULL, `votedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`pollId`, `voterId`), " +
                        "FOREIGN KEY(`pollId`) REFERENCES `polls`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_poll_votes_pollId` ON `poll_votes` (`pollId`)")
            }
        }
    }
}
