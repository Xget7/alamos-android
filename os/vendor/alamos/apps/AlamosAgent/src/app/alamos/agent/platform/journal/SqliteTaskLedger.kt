package app.alamos.agent.platform.journal

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.TaskFacts
import app.alamos.agent.domain.orchestrator.TaskLedger
import app.alamos.agent.domain.orchestrator.TaskRecord
import java.util.UUID

/**
 * The task identity of this user profile in `journal.db`.
 * The database version 4 adds the tables, so the step rows of an older database keep no task link.
 */
internal class SqliteTaskLedger(
    private val database: JournalDatabase,
    private val keep: Int = KEEP_TASKS,
) : TaskLedger {
    private var session: String? = null

    @Synchronized
    override fun sessionId(): String = session ?: readSession().also { session = it }

    override fun selected(): TaskRecord? = database.access { db ->
        val task = db.rawQuery("SELECT $TASK FROM $SELECTION WHERE $SLOT = 1", null).use { rows ->
            if (rows.moveToFirst() && !rows.isNull(0)) rows.getString(0) else null
        } ?: return@access null
        read(db, task)
    }

    override fun find(taskId: String): TaskRecord? = database.access { db -> read(db, taskId) }

    override fun list(): List<TaskRecord> = database.access { db ->
        val ids = db.rawQuery("SELECT $ID FROM $TASK_TABLE ORDER BY $UPDATED DESC", null).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.getString(0)) }
        }
        ids.mapNotNull { read(db, it) }
    }

    override fun save(task: TaskRecord) {
        database.access { db ->
            db.beginTransaction()
            try {
                db.insertWithOnConflict(TASK_TABLE, null, values(task), SQLiteDatabase.CONFLICT_REPLACE)
                select(db, task.id)
                prune(db)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    override fun select(taskId: String?) {
        database.access { db ->
            val exists = taskId != null && db.rawQuery(
                "SELECT 1 FROM $TASK_TABLE WHERE $ID = ?", arrayOf(taskId),
            ).use(Cursor::moveToFirst)
            select(db, taskId?.takeIf { exists })
        }
    }

    override fun remove(taskId: String) {
        database.access { db ->
            db.beginTransaction()
            try {
                db.delete(TASK_TABLE, "$ID = ?", arrayOf(taskId))
                val selected = db.rawQuery("SELECT $TASK FROM $SELECTION WHERE $SLOT = 1", null).use { rows ->
                    if (rows.moveToFirst() && !rows.isNull(0)) rows.getString(0) else null
                }
                if (selected == taskId) select(db, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun readSession(): String = database.access { db ->
        val stored = db.rawQuery("SELECT $ID FROM $SESSION WHERE $SLOT = 1", null).use { rows ->
            if (rows.moveToFirst()) rows.getString(0) else null
        }
        if (stored != null) return@access stored
        val created = UUID.randomUUID().toString()
        db.insertWithOnConflict(SESSION, null, ContentValues().apply {
            put(SLOT, 1)
            put(ID, created)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        created
    }

    private fun read(db: SQLiteDatabase, taskId: String): TaskRecord? =
        db.query(TASK_TABLE, arrayOf(ID, SOURCE, CREATED, FACTS), "$ID = ?", arrayOf(taskId), null, null, null)
            .use { rows ->
                if (!rows.moveToFirst()) return null
                val id = rows.getString(0)
                val source = InputSource.entries.firstOrNull { it.name == rows.getString(1) } ?: return null
                val created = rows.getLong(2)
                val turns = TaskFacts.read(source, created, rows.getString(3)) ?: return null
                TaskRecord(id, source, created, turns)
            }

    private fun values(task: TaskRecord): ContentValues = ContentValues().apply {
        put(ID, task.id)
        put(SOURCE, task.source.name)
        put(CREATED, task.createdAt)
        put(UPDATED, System.currentTimeMillis())
        put(FACTS, TaskFacts.write(task.turns))
    }

    private fun select(db: SQLiteDatabase, taskId: String?) {
        db.insertWithOnConflict(SELECTION, null, ContentValues().apply {
            put(SLOT, 1)
            if (taskId == null) putNull(TASK) else put(TASK, taskId)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun prune(db: SQLiteDatabase) {
        db.execSQL(
            "DELETE FROM $TASK_TABLE WHERE $ID NOT IN (SELECT $ID FROM $TASK_TABLE ORDER BY $UPDATED DESC LIMIT $keep)",
        )
    }

    private companion object {
        const val TASK_TABLE = "tasks"
        const val SELECTION = "task_selection"
        const val SESSION = "task_session"
        const val SLOT = "slot"
        const val ID = "id"
        const val TASK = "task"
        const val SOURCE = "source"
        const val CREATED = "created"
        const val UPDATED = "updated"
        const val FACTS = "facts"
        const val KEEP_TASKS = 20
    }
}
