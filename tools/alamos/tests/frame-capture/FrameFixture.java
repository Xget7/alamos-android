package app.alamos.capturebench;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.View;

public final class FrameFixture extends Activity {
    private View fixture;

    @Override public void onEnterAnimationComplete() {
        super.onEnterAnimationComplete();
        if (fixture != null) {
            fixture.getViewTreeObserver().registerFrameCommitCallback(
                    () -> fixture.setContentDescription("Committed fixture frame"));
            fixture.invalidate();
        }
    }

    static final String SECOND = ".second";
    private static final int BACKGROUND = 0xff345678;
    private static final int ON = 0xffffffff;
    private static final int OFF = 0xff000000;

    static int marker(String packageName) {
        return packageName.endsWith(SECOND) ? 2 : 1;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        int lane = marker(getPackageName());
        fixture = new View(this) {
            private final Paint paint = new Paint();
            private long frame;

            @Override protected void onDraw(Canvas canvas) {
                int width = getWidth();
                int height = getHeight();
                boolean[] bits = FrameMarker.bits(lane, getDisplay().getDisplayId(), ++frame);
                canvas.drawColor(BACKGROUND);
                for (int i = 0; i < bits.length; i++) {
                    paint.setColor(bits[i] ? ON : OFF);
                    int x = FrameMarker.x(i, width);
                    int y = FrameMarker.y(i, height);
                    canvas.drawRect(x, y, x + FrameMarker.BLOCK, y + FrameMarker.BLOCK, paint);
                }
                postInvalidateOnAnimation();
            }
        };
        setContentView(fixture);
    }
}
