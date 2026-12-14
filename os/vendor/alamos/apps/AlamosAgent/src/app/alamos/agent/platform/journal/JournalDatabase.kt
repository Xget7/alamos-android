package app.alamos.agent.platform.journal

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Looper
import java.io.File

internal class JournalDatabase(
    context: Context,
    private val schema: DatabaseSchema,
) : AutoCloseable {
    private val context = context.applicationContext
    private var helper: Helper? = null
    private var closed = false

    @Synchronized
    fun insert(table: String, values: ContentValues) {
        access { it.insertOrThrow(table, null, values) }
    }

    @Synchronized
    fun <T> access(block: (SQLiteDatabase) -> T): T {
        check(!closed) { "Journal is closed" }
        return block((helper ?: open()).writableDatabase)
    }

    private fun open(): Helper {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Open the journal on a worker thread" }
        return Helper().also {
            it.writableDatabase
            helper = it
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        helper?.close()
        helper = null
    }

    private inner class Helper : SQLiteOpenHelper(
        context,
        File(context.noBackupFilesDir, schema.file).absolutePath,
        schema.version,
        SQLiteDatabase.OpenParams.Builder()
            .setSynchronousMode(FULL_SYNC)
            .build(),
    ) {
        init {
            setWriteAheadLoggingEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            onUpgrade(db, 0, schema.version)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            for (version in oldVersion + 1..newVersion) {
                schema.migrateTo(version, db::execSQL)
            }
        }
    }

    private companion object {
        const val FULL_SYNC = "FULL"
    }
}
