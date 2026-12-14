package app.alamos.ocr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class RecognitionSlotsTest {
    @Test public void stalledWorkRetainsCapacityUntilWatchdogRestartsProcess() throws Exception {
        ScheduledThreadPoolExecutor watchdog = new ScheduledThreadPoolExecutor(1);
        CountDownLatch restarted = new CountDownLatch(1);
        RecognitionSlots slots = new RecognitionSlots(1, watchdog, 0, restarted::countDown);
        try {
            RecognitionSlots.Slot stalled = slots.tryStart();
            assertNotNull(stalled);
            assertTrue(restarted.await(5, TimeUnit.SECONDS));
            assertNull(slots.tryStart());
            assertFalse(stalled.finish(() -> { throw new AssertionError("Late cleanup"); }));

            RecognitionSlots nextProcess = new RecognitionSlots(1, watchdog, 60_000, () -> {});
            RecognitionSlots.Slot next = nextProcess.tryStart();
            assertNotNull(next);
            assertTrue(next.finish(() -> {}));
        } finally {
            watchdog.shutdownNow();
        }
    }

    @Test public void completionCancelsWatchdogAndReleasesCapacityOnce() {
        ScheduledThreadPoolExecutor watchdog = new ScheduledThreadPoolExecutor(1);
        watchdog.setRemoveOnCancelPolicy(true);
        AtomicInteger releases = new AtomicInteger();
        RecognitionSlots slots = new RecognitionSlots(1, watchdog, 60_000, () -> {});
        try {
            RecognitionSlots.Slot inFlight = slots.tryStart();
            assertNotNull(inFlight);
            assertNull(slots.tryStart());
            assertEquals(1, watchdog.getQueue().size());
            assertTrue(inFlight.finish(releases::incrementAndGet));
            assertFalse(inFlight.finish(releases::incrementAndGet));
            assertEquals(1, releases.get());
            assertTrue(watchdog.getQueue().isEmpty());

            RecognitionSlots.Slot next = slots.tryStart();
            assertNotNull(next);
            assertTrue(next.finish(() -> {}));
        } finally {
            watchdog.shutdownNow();
        }
    }
}
