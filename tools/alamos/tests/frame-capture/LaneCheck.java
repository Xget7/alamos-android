package app.alamos.capturebench;

final class LaneCheck {
    static final String FRESH = "fresh";
    static final String STALE = "stale";
    static final String WRONG_SCREEN = "wrong_screen";
    static final String WRONG_DISPLAY = "wrong_display";
    static final String UNREADABLE = "unreadable";

    private final int marker;
    private int display = -1;
    private long sequence = -1;

    LaneCheck(int marker) {
        this.marker = marker;
    }

    String check(FrameMarker.Frame frame) {
        if (frame == null) return UNREADABLE;
        if (frame.lane() != marker) return WRONG_SCREEN;
        if (display != -1 && frame.display() != display) return WRONG_DISPLAY;
        if (frame.sequence() <= sequence) return STALE;
        display = frame.display();
        sequence = frame.sequence();
        return FRESH;
    }
}
