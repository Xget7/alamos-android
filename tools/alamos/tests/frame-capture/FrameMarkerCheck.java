package app.alamos.capturebench;

import java.nio.ByteBuffer;

final class FrameMarkerCheck {
    private static final int WIDTH = 720;
    private static final int HEIGHT = 1280;
    private static final int PIXEL = 4;
    private static final int ROW = WIDTH * PIXEL + 64;

    private FrameMarkerCheck() {}

    static ByteBuffer image(boolean[] bits) {
        ByteBuffer rgba = ByteBuffer.allocate(ROW * HEIGHT);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int at = y * ROW + x * PIXEL;
                rgba.put(at, (byte) 0x34).put(at + 1, (byte) 0x56).put(at + 2, (byte) 0x78).put(at + 3, (byte) 0xff);
            }
        }
        if (bits == null) return rgba;
        for (int i = 0; i < bits.length; i++) {
            byte value = (byte) (bits[i] ? 0xff : 0);
            for (int y = FrameMarker.y(i, HEIGHT); y < FrameMarker.y(i, HEIGHT) + FrameMarker.BLOCK; y++) {
                for (int x = FrameMarker.x(i, WIDTH); x < FrameMarker.x(i, WIDTH) + FrameMarker.BLOCK; x++) {
                    int at = y * ROW + x * PIXEL;
                    rgba.put(at, value).put(at + 1, value).put(at + 2, value);
                }
            }
        }
        return rgba;
    }

    static FrameMarker.Frame read(ByteBuffer rgba) {
        return FrameMarker.read(rgba, WIDTH, HEIGHT, ROW, PIXEL);
    }

    static FrameMarker.Frame frame(int lane, int display, long sequence) {
        return read(image(FrameMarker.bits(lane, display, sequence)));
    }

    static void expect(String expected, String actual, String name) {
        if (!expected.equals(actual)) throw new AssertionError(name + ": expected " + expected + ", got " + actual);
    }

    public static void main(String[] args) {
        var decoded = frame(2, 4097, 4_000_000_000L);
        if (!new FrameMarker.Frame(2, 4097, 4_000_000_000L).equals(decoded)) {
            throw new AssertionError("round trip: " + decoded);
        }
        var lane = new LaneCheck(1);
        expect(LaneCheck.FRESH, lane.check(frame(1, 17, 5)), "first frame");
        expect(LaneCheck.STALE, lane.check(frame(1, 17, 5)), "same frame again");
        expect(LaneCheck.STALE, lane.check(frame(1, 17, 4)), "older frame");
        expect(LaneCheck.WRONG_SCREEN, lane.check(frame(2, 18, 9)), "other screen");
        expect(LaneCheck.WRONG_DISPLAY, lane.check(frame(1, 18, 9)), "other display");
        expect(LaneCheck.UNREADABLE, lane.check(read(image(null))), "no marker");
        boolean[] flipped = FrameMarker.bits(1, 17, 9);
        flipped[40] = !flipped[40];
        expect(LaneCheck.UNREADABLE, lane.check(read(image(flipped))), "damaged marker");
        expect(LaneCheck.FRESH, lane.check(frame(1, 17, 6)), "next frame");
        System.out.println("frame marker checks passed");
    }
}
