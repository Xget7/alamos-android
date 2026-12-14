package app.alamos.agent.platform.journal

import android.content.ContentValues
import app.alamos.agent.domain.executor.AttachmentRecord
import app.alamos.agent.domain.executor.AttachmentState
import app.alamos.agent.domain.executor.ReceiptAttachment
import app.alamos.agent.domain.executor.ReceiptAttachments

internal class SqliteReceiptAttachments(private val database: JournalDatabase) : ReceiptAttachments {
    override fun dispatched(attachment: ReceiptAttachment, field: String?) {
        val values = ContentValues().apply {
            put(RUN, attachment.runId)
            put(ROW, attachment.transaction)
            put(RECEIPT, attachment.receipt)
            put(FIELD, field)
            put(STATE, AttachmentState.DISPATCHED.name)
        }
        database.access { it.replaceOrThrow(TABLE, null, values) }
    }

    override fun confirmed(attachment: ReceiptAttachment) {
        val values = ContentValues().apply { put(STATE, AttachmentState.CONFIRMED.name) }
        database.access {
            it.update(TABLE, values, "$RUN = ? AND $ROW = ? AND $RECEIPT = ?",
                arrayOf(attachment.runId, attachment.transaction, attachment.receipt))
        }
    }

    override fun recorded(runId: String): List<AttachmentRecord> = database.access { db ->
        db.query(TABLE, arrayOf(ROW, RECEIPT, FIELD, STATE), "$RUN = ?", arrayOf(runId), null, null, null).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val state = AttachmentState.entries.firstOrNull { it.name == rows.getString(3) } ?: AttachmentState.CONFIRMED
                    add(AttachmentRecord(ReceiptAttachment(runId, rows.getString(0), rows.getString(1)),
                        if (rows.isNull(2)) null else rows.getString(2), state))
                }
            }
        }
    }

    override fun started(turn: Int, attachment: ReceiptAttachment) {
        val values = ContentValues().apply {
            put(RUN, attachment.runId)
            put(TURN, turn)
            put(ROW, attachment.transaction)
            put(RECEIPT, attachment.receipt)
        }
        database.access { it.replaceOrThrow(TURNS, null, values) }
    }

    override fun turns(runId: String): Map<Int, ReceiptAttachment> = database.access { db ->
        db.query(TURNS, arrayOf(TURN, ROW, RECEIPT), "$RUN = ?", arrayOf(runId), null, null, null).use { rows ->
            buildMap {
                while (rows.moveToNext()) put(rows.getInt(0), ReceiptAttachment(runId, rows.getString(1), rows.getString(2)))
            }
        }
    }

    override fun clear(runId: String) {
        database.access { db ->
            db.delete(TABLE, "$RUN = ?", arrayOf(runId))
            db.delete(TURNS, "$RUN = ?", arrayOf(runId))
        }
    }

    private companion object {
        const val TABLE = "attachments"
        const val TURNS = "turns"
        const val TURN = "turn"
        const val RUN = "run"
        const val ROW = "transaction_row"
        const val RECEIPT = "receipt"
        const val FIELD = "field"
        const val STATE = "state"
    }
}
