package app.alamos.capturebench;

import java.nio.ByteBuffer;

final class FrameMarker {
    static final int BLOCK = 24;
    static final int COLUMNS = 8;
    static final int BITS = 72;
    static final int ROWS = BITS / COLUMNS;
    private static final int WORD_BITS = 64;
    private static final int MAGIC = 0xb1;
    private static final int HIGH = 128;

    record Frame(int lane, int display, long sequence) {}

    private FrameMarker() {}

    static boolean[] bits(int lane, int display, long sequence) {
        long word = ((long) MAGIC << 56) | ((long) (lane & 0xff) << 48)
                | ((long) (display & 0xffff) << 32) | (sequence & 0xffffffffL);
        int sum = checksum(word);
        boolean[] bits = new boolean[BITS];
        for (int i = 0; i < WORD_BITS; i++) bits[i] = ((word >>> (WORD_BITS - 1 - i)) & 1) != 0;
        for (int i = WORD_BITS; i < BITS; i++) bits[i] = ((sum >>> (BITS - 1 - i)) & 1) != 0;
        return bits;
    }

    static int left(int width) {
        return (width - COLUMNS * BLOCK) / 2;
    }

    static int top(int height) {
        return (height - ROWS * BLOCK) / 2;
    }

    static int x(int bit, int width) {
        return left(width) + (bit % COLUMNS) * BLOCK;
    }

    static int y(int bit, int height) {
        return top(height) + (bit / COLUMNS) * BLOCK;
    }

    static Frame read(ByteBuffer rgba, int width, int height, int rowStride, int pixelStride) {
        if (width < COLUMNS * BLOCK || height < ROWS * BLOCK || pixelStride < 3) return null;
        long word = 0;
        int sum = 0;
        for (int i = 0; i < BITS; i++) {
            int at = (y(i, height) + BLOCK / 2) * rowStride + (x(i, width) + BLOCK / 2) * pixelStride;
            if (at + 2 >= rgba.limit()) return null;
            int high = 0;
            for (int c = 0; c < 3; c++) if ((rgba.get(at + c) & 0xff) >= HIGH) high++;
            if (high != 0 && high != 3) return null;
            int bit = high == 3 ? 1 : 0;
            if (i < WORD_BITS) word = (word << 1) | bit;
            else sum = (sum << 1) | bit;
        }
        if ((int) (word >>> 56) != MAGIC || sum != checksum(word)) return null;
        return new Frame((int) (word >>> 48) & 0xff, (int) (word >>> 32) & 0xffff, word & 0xffffffffL);
    }

    private static int checksum(long word) {
        int sum = 0x5a;
        for (int i = 0; i < 8; i++) sum ^= (int) (word >>> (8 * i)) & 0xff;
        return sum;
    }
}
