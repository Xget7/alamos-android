package app.alamos.agent.platform.journal

internal interface DatabaseSchema {
    val file: String
    val version: Int
    fun migrateTo(version: Int, execute: (String) -> Unit)
}
