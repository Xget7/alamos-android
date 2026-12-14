package app.alamos.agent.platform.device.screen

import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RgbaRowsTest {
    @Test
    fun cropUsesBufferPositionAndNeverReadsPadding() {
        val buffer = ByteBuffer.wrap(ByteArray(31)).apply { position(3) }
        buffer.put(3 + 16 + 4, 0x11).put(3 + 16 + 5, 0x22).put(3 + 16 + 6, 0x33).put(3 + 16 + 7, -1)
        val rows = requireNotNull(RgbaRows.crop(buffer, 16, 1, 0, 3, 2, 1280))
        val row = IntArray(rows.width)
        rows.read(1, row)
        assertEquals(listOf(0xff112233.toInt(), 0), row.toList())
        buffer.limit(buffer.limit() - 1)
        assertNull(RgbaRows.crop(buffer, 16, 1, 0, 3, 2, 1280))
        assertNull(RgbaRows.crop(buffer, 4, 1, 0, 3, 2, 1280))
    }

    @Test
    fun downsamplesToTheBudgetBeforeAllocatingTheBitmap() {
        val rows = requireNotNull(RgbaRows.crop(ByteBuffer.allocate(160), 40, 0, 0, 10, 4, 5))
        assertEquals(5, rows.width)
        assertEquals(2, rows.height)
    }
}
