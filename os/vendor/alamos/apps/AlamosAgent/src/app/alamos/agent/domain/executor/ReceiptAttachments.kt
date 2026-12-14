package app.alamos.agent.domain.executor

internal data class ReceiptAttachment(val runId: String, val transaction: String, val receipt: String)

internal enum class AttachmentState { DISPATCHED, CONFIRMED }

internal data class AttachmentRecord(val attachment: ReceiptAttachment, val field: String?, val state: AttachmentState)

internal interface ReceiptAttachments {
    fun dispatched(attachment: ReceiptAttachment, field: String?)
    fun confirmed(attachment: ReceiptAttachment)
    fun recorded(runId: String): List<AttachmentRecord>
    fun started(turn: Int, attachment: ReceiptAttachment)
    fun turns(runId: String): Map<Int, ReceiptAttachment>
    fun clear(runId: String)
}

internal object NoReceiptAttachments : ReceiptAttachments {
    override fun dispatched(attachment: ReceiptAttachment, field: String?) = Unit
    override fun confirmed(attachment: ReceiptAttachment) = Unit
    override fun recorded(runId: String): List<AttachmentRecord> = emptyList()
    override fun started(turn: Int, attachment: ReceiptAttachment) = Unit
    override fun turns(runId: String): Map<Int, ReceiptAttachment> = emptyMap()
    override fun clear(runId: String) = Unit
}
