-- 004 — v1.2 (Group A, docs/13)
--   * tickets.completed_at: stamped when a ticket first reaches DONE
--     (avg open→done stats, Android Room v3 mirrors this).
--   * Approver tables already exist (002_office_queue_briefing.sql);
--     no new tables here.
-- Re-runnable (IF NOT EXISTS).

ALTER TABLE tickets ADD COLUMN IF NOT EXISTS completed_at TIMESTAMPTZ;
