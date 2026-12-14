package app.alamos.agent.domain.link

import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

class LimitedReadTest {
    @Test
    fun `a stream up to the limit is read whole`() {
        val bytes = ByteArray(10_000) { it.toByte() }

        assertContentEquals(bytes, LimitedRead.read(ByteArrayInputStream(bytes), 10_000))
        assertContentEquals(ByteArray(0), LimitedRead.read(ByteArrayInputStream(ByteArray(0)), 10))
    }

    @Test
    fun `a stream over the limit gives nothing`() {
        assertNull(LimitedRead.read(ByteArrayInputStream(ByteArray(10_001)), 10_000))
    }
}
