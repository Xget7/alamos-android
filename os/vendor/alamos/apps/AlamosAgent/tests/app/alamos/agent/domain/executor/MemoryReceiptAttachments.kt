package app.alamos.agent.domain.executor

internal class MemoryReceiptAttachments : ReceiptAttachments {
    val records = LinkedHashMap<ReceiptAttachment, AttachmentRecord>()
    val turns = LinkedHashMap<Pair<String, Int>, ReceiptAttachment>()

    override fun dispatched(attachment: ReceiptAttachment, field: String?) {
        records[attachment] = AttachmentRecord(attachment, field, AttachmentState.DISPATCHED)
    }

    override fun confirmed(attachment: ReceiptAttachment) {
        records[attachment]?.let { records[attachment] = it.copy(state = AttachmentState.CONFIRMED) }
    }

    override fun recorded(runId: String) = records.values.filter { it.attachment.runId == runId }

    override fun started(turn: Int, attachment: ReceiptAttachment) {
        turns[attachment.runId to turn] = attachment
    }

    override fun turns(runId: String) = turns.filterKeys { it.first == runId }.mapKeys { it.key.second }

    override fun clear(runId: String) {
        records.keys.removeAll { it.runId == runId }
        turns.keys.removeAll { it.first == runId }
    }
}
