package app.alamos.ocr;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class RecognitionSlots {
    private final Semaphore capacity;
    private final ScheduledExecutorService watchdog;
    private final long timeoutMillis;
    private final Runnable restartProcess;

    RecognitionSlots(int capacity, ScheduledExecutorService watchdog, long timeoutMillis,
            Runnable restartProcess) {
        this.capacity = new Semaphore(capacity);
        this.watchdog = watchdog;
        this.timeoutMillis = timeoutMillis;
        this.restartProcess = restartProcess;
    }

    Slot tryStart() {
        return capacity.tryAcquire() ? new Slot() : null;
    }

    final class Slot {
        private final AtomicBoolean finished = new AtomicBoolean();
        private final ScheduledFuture<?> deadline = watchdog.schedule(() -> {
            if (finished.compareAndSet(false, true)) restartProcess.run();
        }, timeoutMillis, TimeUnit.MILLISECONDS);

        boolean finish(Runnable cleanup) {
            if (!finished.compareAndSet(false, true)) return false;
            deadline.cancel(false);
            try {
                cleanup.run();
            } finally {
                capacity.release();
            }
            return true;
        }
    }
}
