package app.alamos.agent.domain.agent

internal object NetAddress {
    private const val V4_BYTES = 4
    private const val V6_BYTES = 16
    private const val V6_GROUPS = 8
    private const val GROUP_DIGITS = 4
    private const val BYTE_VALUES = 256L
    private const val DOTS = '.'
    private const val COLON = ':'
    private const val COMPRESSED = "::"
    private const val ZONE = '%'
    private const val HEX_PREFIX = "0x"
    private const val OCTAL_PREFIX = '0'
    private const val BLOCK_MARK = '/'
    private const val DECIMAL = 10
    private const val OCTAL = 8
    private const val HEX = 16

    private val NON_PUBLIC_V4 = listOf(
        "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24",
        "192.88.99.0/24", "192.168.0.0/16", "198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4",
    ).map(::block)

    private val GLOBAL_V6 = block("2000::/3")

    private val NON_PUBLIC_V6 = listOf("2001::/23", "2001:db8::/32", "2002::/16", "3fff::/20").map(::block)

    private class Block(val prefix: ByteArray, val bits: Int) {
        fun holds(address: ByteArray): Boolean {
            if (address.size != prefix.size) return false
            for (bit in 0 until bits) {
                val mask = 0x80 shr (bit % 8)
                if ((address[bit / 8].toInt() and mask) != (prefix[bit / 8].toInt() and mask)) return false
            }
            return true
        }
    }

    private fun block(text: String): Block {
        val (address, bits) = text.split(BLOCK_MARK)
        return Block(checkNotNull(ipv4(address) ?: ipv6(address)), bits.toInt())
    }

    fun public(address: ByteArray): Boolean = when (address.size) {
        V4_BYTES -> NON_PUBLIC_V4.none { it.holds(address) }
        V6_BYTES -> GLOBAL_V6.holds(address) && NON_PUBLIC_V6.none { it.holds(address) }
        else -> false
    }

    fun endsInNumber(host: String): Boolean {
        val last = host.split(DOTS).last()
        return last.isNotEmpty() && (last.all { it in '0'..'9' } || number(last) != null)
    }

    fun ipv4(host: String): ByteArray? {
        val parts = host.split(DOTS)
        if (parts.size > V4_BYTES) return null
        val numbers = parts.map { number(it) ?: return null }
        if (numbers.dropLast(1).any { it >= BYTE_VALUES }) return null
        var limit = 1L
        repeat(V4_BYTES - numbers.size + 1) { limit *= BYTE_VALUES }
        if (numbers.last() >= limit) return null
        var value = numbers.last()
        numbers.dropLast(1).forEachIndexed { index, part ->
            var shifted = part
            repeat(V4_BYTES - 1 - index) { shifted *= BYTE_VALUES }
            value += shifted
        }
        return ByteArray(V4_BYTES) { index -> (value shr (8 * (V4_BYTES - 1 - index))).toByte() }
    }

    private fun number(part: String): Long? {
        if (part.isEmpty()) return null
        val (radix, digits) = when {
            part.startsWith(HEX_PREFIX, ignoreCase = true) -> HEX to part.drop(HEX_PREFIX.length)
            part.length > 1 && part.first() == OCTAL_PREFIX -> OCTAL to part.drop(1)
            else -> DECIMAL to part
        }
        if (digits.isEmpty()) return 0L
        if (!digits.all { Character.digit(it, radix) >= 0 }) return null
        return digits.toLongOrNull(radix)
    }

    fun ipv6(text: String): ByteArray? {
        if (text.isEmpty() || ZONE in text) return null
        val halves = text.split(COMPRESSED)
        if (halves.size > 2) return null
        val compressed = halves.size == 2
        val left = groups(halves[0], embedsV4 = !compressed) ?: return null
        val right = if (compressed) groups(halves[1], embedsV4 = true) ?: return null else emptyList()
        val count = left.size + right.size
        if (if (compressed) count >= V6_GROUPS else count != V6_GROUPS) return null
        val all = left + List(V6_GROUPS - count) { 0 } + right
        return ByteArray(V6_BYTES) { index -> (all[index / 2] shr (if (index % 2 == 0) 8 else 0)).toByte() }
    }

    private fun groups(side: String, embedsV4: Boolean): List<Int>? {
        if (side.isEmpty()) return emptyList()
        val parts = side.split(COLON)
        return parts.flatMapIndexed { index, part ->
            when {
                embedsV4 && index == parts.lastIndex && DOTS in part -> embedded(part) ?: return null
                part.length in 1..GROUP_DIGITS && part.all { Character.digit(it, HEX) >= 0 } -> listOf(part.toInt(HEX))
                else -> return null
            }
        }
    }

    private fun embedded(part: String): List<Int>? {
        val parts = part.split(DOTS)
        if (parts.size != V4_BYTES) return null
        val bytes = parts.map { piece ->
            if (piece.isEmpty() || piece.length > 3 || !piece.all { it in '0'..'9' } || (piece.length > 1 && piece.first() == OCTAL_PREFIX)) return null
            piece.toInt().takeIf { it < BYTE_VALUES } ?: return null
        }
        return listOf((bytes[0] shl 8) or bytes[1], (bytes[2] shl 8) or bytes[3])
    }
}
