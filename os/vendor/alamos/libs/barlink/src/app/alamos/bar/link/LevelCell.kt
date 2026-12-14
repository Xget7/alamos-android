package app.alamos.bar.link

import android.os.SharedMemory
import android.system.OsConstants
import java.io.Closeable
import java.nio.ByteBuffer

class LevelCell private constructor(val memory: SharedMemory, private val cell: ByteBuffer) : Closeable {
    fun write(level: Float) {
        cell.putFloat(0, level)
    }

    fun read(): Float = cell.getFloat(0)

    override fun close() {
        SharedMemory.unmap(cell)
        memory.close()
    }

    companion object {
        private const val NAME = "alamos-bar-level"

        fun create(): LevelCell {
            val memory = SharedMemory.create(NAME, Float.SIZE_BYTES)
            val cell = memory.mapReadWrite()
            memory.setProtect(OsConstants.PROT_READ)
            return LevelCell(memory, cell)
        }

        fun open(memory: SharedMemory): LevelCell = LevelCell(memory, memory.mapReadOnly())
    }
}
