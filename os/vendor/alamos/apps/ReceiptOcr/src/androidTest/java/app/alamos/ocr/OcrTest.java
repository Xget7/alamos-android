package app.alamos.ocr;

import android.content.Context;
import android.graphics.*;
import android.hardware.HardwareBuffer;
import android.os.SystemClock;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import android.net.Uri;
import android.os.Bundle;
import java.util.concurrent.*;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class OcrTest {
    private Bundle readFrame(Context app, HardwareBuffer frame) {
        Bundle extras = new Bundle();
        extras.putParcelable(OcrRpc.FRAME_EXTRA, frame);
        return app.getContentResolver().call(Uri.parse("content://" + OcrRpc.AUTHORITY),
                OcrRpc.PROVIDER_READ_METHOD, null, extras);
    }

    private String read(Context app, String amount) {
        Bitmap pixels = Bitmap.createBitmap(720, 240, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(pixels);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(56);
        canvas.drawText("Hotel receipt", 25, 75, paint);
        canvas.drawText("Total " + amount, 25, 175, paint);
        Bitmap hardware = pixels.copy(Bitmap.Config.HARDWARE, false);
        pixels.recycle();
        long start = SystemClock.elapsedRealtime();
        try (HardwareBuffer frame = hardware.getHardwareBuffer()) {
            Bundle reply = readFrame(app, frame);
            String text = reply.getString(OcrRpc.TEXT_RESULT);
            assertTrue("OCR failed: " + reply.getString(OcrRpc.ERROR_RESULT), text != null);
            Log.i("ReceiptOcrTest", "bridge_ms=" + (SystemClock.elapsedRealtime() - start));
            return text;
        } finally { hardware.recycle(); }
    }

    @Test public void oversizedFramesDoNotUseRecognitionCapacity() {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        try (HardwareBuffer frame = HardwareBuffer.create(4096, 2048,
                HardwareBuffer.RGBA_8888, 1, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)) {
            for (int i = 0; i <= OcrRpc.MAX_IN_FLIGHT; i++) {
                Bundle reply = readFrame(app, frame);
                assertEquals("INVALID_ARGUMENT", reply.getString(OcrRpc.ERROR_RESULT));
            }
        }
        assertTrue(read(app, "42.90").contains("42.90"));
    }

    @Test public void readTwoIndependentFrames() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ExecutorService clients = Executors.newFixedThreadPool(2);
        try {
            assertTrue(read(app, "42.90").contains("42.90"));
            for (int i = 0; i < 5; i++) {
                Future<String> bank = clients.submit(() -> read(app, "10.23"));
                Future<String> photos = clients.submit(() -> read(app, "67.89"));
                assertTrue(bank.get(10, TimeUnit.SECONDS).contains("10.23"));
                assertTrue(photos.get(10, TimeUnit.SECONDS).contains("67.89"));
            }
        } finally {
            clients.shutdownNow();
        }
    }
}
