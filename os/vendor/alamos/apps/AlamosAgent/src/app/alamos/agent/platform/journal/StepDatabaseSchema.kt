package app.alamos.agent.platform.journal

internal object StepDatabaseSchema : DatabaseSchema {
    override val file = "journal.db"
    override val version = 6

    override fun migrateTo(version: Int, execute: (String) -> Unit) {
        when (version) {
            1 -> {
                execute("""
                    CREATE TABLE IF NOT EXISTS steps (
                        id INTEGER PRIMARY KEY,
                        at INTEGER NOT NULL,
                        run TEXT NOT NULL,
                        version INTEGER NOT NULL,
                        step INTEGER NOT NULL,
                        app TEXT,
                        kind TEXT NOT NULL,
                        detail TEXT NOT NULL
                    )
                """.trimIndent())
                execute("DROP TABLE IF EXISTS journal")
                execute("""
                    UPDATE steps SET kind = 'late_action', detail = 'DONE'
                    WHERE kind = 'after' AND detail = 'ACTED_AFTER_END'
                """.trimIndent())
                execute("""
                    UPDATE steps SET kind = 'no_action'
                    WHERE kind = 'after' AND NOT EXISTS (
                        SELECT 1 FROM steps AS acted
                        WHERE acted.run = steps.run AND acted.step = steps.step AND acted.kind = 'before'
                    )
                """.trimIndent())
            }
            2 -> execute("ALTER TABLE steps ADD COLUMN timing TEXT")
            3 -> {
                execute("""
                    CREATE TABLE IF NOT EXISTS recovery (
                        slot INTEGER PRIMARY KEY CHECK (slot = 1),
                        run TEXT NOT NULL,
                        detail TEXT NOT NULL
                    )
                """.trimIndent())
                execute("CREATE INDEX IF NOT EXISTS steps_run_kind ON steps (run, kind)")
            }
            4 -> {
                execute("""
                    CREATE TABLE IF NOT EXISTS tasks (
                        id TEXT PRIMARY KEY,
                        source TEXT NOT NULL,
                        created INTEGER NOT NULL,
                        updated INTEGER NOT NULL,
                        facts TEXT NOT NULL
                    )
                """.trimIndent())
                execute("""
                    CREATE TABLE IF NOT EXISTS task_selection (
                        slot INTEGER PRIMARY KEY CHECK (slot = 1),
                        task TEXT
                    )
                """.trimIndent())
                execute("""
                    CREATE TABLE IF NOT EXISTS task_session (
                        slot INTEGER PRIMARY KEY CHECK (slot = 1),
                        id TEXT NOT NULL
                    )
                """.trimIndent())
                execute("CREATE INDEX IF NOT EXISTS tasks_updated ON tasks (updated)")
            }
            5 -> {
                execute("""
                    CREATE TABLE IF NOT EXISTS attachments (
                        run TEXT NOT NULL,
                        transaction_row TEXT NOT NULL,
                        receipt TEXT NOT NULL,
                        field TEXT,
                        state TEXT NOT NULL,
                        PRIMARY KEY (run, transaction_row, receipt)
                    )
                """.trimIndent())
                execute("""
                    CREATE TABLE IF NOT EXISTS turns (
                        run TEXT NOT NULL,
                        turn INTEGER NOT NULL,
                        transaction_row TEXT NOT NULL,
                        receipt TEXT NOT NULL,
                        PRIMARY KEY (run, turn)
                    )
                """.trimIndent())
            }
            6 -> {
                execute("""
                    CREATE TABLE IF NOT EXISTS agent_sessions (
                        id TEXT PRIMARY KEY,
                        updated INTEGER NOT NULL,
                        messages TEXT NOT NULL
                    )
                """.trimIndent())
                execute("""
                    CREATE TABLE IF NOT EXISTS agent_session_selection (
                        slot INTEGER PRIMARY KEY CHECK (slot = 1),
                        session TEXT
                    )
                """.trimIndent())
                execute("CREATE INDEX IF NOT EXISTS agent_sessions_updated ON agent_sessions (updated)")
            }
            else -> error("Unknown step database version $version")
        }
    }
}
