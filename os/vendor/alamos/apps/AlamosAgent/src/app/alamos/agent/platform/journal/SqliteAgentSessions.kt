package app.alamos.agent.platform.journal

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import app.alamos.agent.domain.agent.AgentSession
import app.alamos.agent.domain.agent.AgentSessionFacts
import app.alamos.agent.domain.agent.AgentSessions
import app.alamos.agent.domain.agent.ChatSummary

internal class SqliteAgentSessions(
    private val database: JournalDatabase,
    private val keep: Int = KEEP_SESSIONS,
) : AgentSessions {
    override fun current(): AgentSession? = database.access { db ->
        val id = db.rawQuery("SELECT $SESSION FROM $SELECTION WHERE $SLOT = 1", null).use { rows ->
            if (rows.moveToFirst() && !rows.isNull(0)) rows.getString(0) else null
        } ?: return@access null
        db.query(TABLE, arrayOf(MESSAGES), "$ID = ?", arrayOf(id), null, null, null).use { rows ->
            if (rows.moveToFirst()) AgentSessionFacts.read(id, rows.getString(0)) else null
        }
    }

    override fun save(session: AgentSession) {
        database.access { db ->
            db.beginTransaction()
            try {
                db.insertWithOnConflict(TABLE, null, ContentValues().apply {
                    put(ID, session.id)
                    put(UPDATED, System.currentTimeMillis())
                    put(MESSAGES, AgentSessionFacts.write(session))
                }, SQLiteDatabase.CONFLICT_REPLACE)
                select(db, session.id)
                db.execSQL(
                    "DELETE FROM $TABLE WHERE $ID NOT IN (SELECT $ID FROM $TABLE ORDER BY $UPDATED DESC LIMIT $keep)",
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    override fun clear() {
        database.access { db -> select(db, null) }
    }

    override fun list(): List<ChatSummary> = database.access { db ->
        db.query(TABLE, arrayOf(ID, UPDATED, MESSAGES), null, null, null, null, "$UPDATED DESC").use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val session = AgentSessionFacts.read(rows.getString(0), rows.getString(2)) ?: continue
                    ChatSummary.of(session, rows.getLong(1))?.let(::add)
                }
            }
        }
    }

    override fun find(id: String): AgentSession? = database.access { db ->
        db.query(TABLE, arrayOf(MESSAGES), "$ID = ?", arrayOf(id), null, null, null).use { rows ->
            if (rows.moveToFirst()) AgentSessionFacts.read(id, rows.getString(0)) else null
        }
    }

    override fun select(id: String) {
        database.access { db -> select(db, id) }
    }

    private fun select(db: SQLiteDatabase, id: String?) {
        db.insertWithOnConflict(SELECTION, null, ContentValues().apply {
            put(SLOT, 1)
            if (id == null) putNull(SESSION) else put(SESSION, id)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private companion object {
        const val TABLE = "agent_sessions"
        const val SELECTION = "agent_session_selection"
        const val SLOT = "slot"
        const val SESSION = "session"
        const val ID = "id"
        const val UPDATED = "updated"
        const val MESSAGES = "messages"
        const val KEEP_SESSIONS = 20
    }
}
