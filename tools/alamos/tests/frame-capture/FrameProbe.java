package app.alamos.capturebench;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.IntentSender;
import android.media.Image;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.SystemClock;
import android.util.Log;
import com.android.extensions.computercontrol.ComputerControlExtensions;
import com.android.extensions.computercontrol.ComputerControlSession;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

public final class FrameProbe extends Instrumentation {
    private static final String TAG = "AlamosFrameBench";
    private static final String PACKAGE = "app.alamos.capturebench";
    private Bundle arguments;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        arguments = args;
        start();
    }

    @Override public void onStart() {
        Bundle output = new Bundle();
        List<ComputerControlSession> sessions = new ArrayList<>();
        Activity foreground = null;
        int result = Activity.RESULT_CANCELED;
        String run = arguments.getString("run");
        int lanes = Integer.parseInt(arguments.getString("lanes"));
        int frames = Integer.parseInt(arguments.getString("frames"));
        var workers = Executors.newFixedThreadPool(lanes);
        try {
            String agent = getTargetContext().getPackageName();
            foreground = startActivitySync(new Intent().setClassName(agent, agent + ".probe.HiddenSettingsProbe")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            // ComputerControl requires a visible assistant window before it can open a session.
            awaitFocus(foreground);
            List<String> targets = new ArrayList<>();
            for (int i = 0; i < lanes; i++) {
                String target = i == 0 ? PACKAGE : PACKAGE + FrameFixture.SECOND;
                targets.add(target);
                var session = open(foreground, target);
                sessions.add(session);
                session.launchApplication(target);
                awaitWindow(session, target);
            }

            CountDownLatch ready = new CountDownLatch(lanes);
            CountDownLatch begin = new CountDownLatch(1);
            List<Future<JSONArray>> jobs = new ArrayList<>();
            for (int i = 0; i < lanes; i++) {
                final int lane = i;
                var session = sessions.get(i);
                var check = new LaneCheck(FrameFixture.marker(targets.get(i)));
                jobs.add(workers.submit(() -> {
                    ready.countDown();
                    begin.await();
                    JSONArray samples = new JSONArray();
                    for (int j = 0; j < frames; j++) samples.put(capture(session, lane, j, check));
                    return samples;
                }));
            }
            if (!ready.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("workers");
            Log.i(TAG, "begin " + run);
            begin.countDown();
            JSONArray samples = new JSONArray();
            for (var job : jobs) {
                var laneSamples = job.get(120, TimeUnit.SECONDS);
                for (int j = 0; j < laneSamples.length(); j++) samples.put(laneSamples.get(j));
            }
            output.putString("samples", samples.toString());
            result = Activity.RESULT_OK;
        } catch (Exception e) {
            output.putString("failure", e.toString());
        } finally {
            Log.i(TAG, "end " + run);
            workers.shutdownNow();
            for (var session : sessions) session.close();
            if (foreground != null) runOnMainSync(foreground::finish);
            finish(result, output);
        }
    }

    private void awaitFocus(Activity activity) {
        long end = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < end) {
            boolean[] focused = new boolean[1];
            runOnMainSync(() -> focused[0] = activity.hasWindowFocus());
            if (focused[0]) return;
            SystemClock.sleep(25);
        }
        throw new IllegalStateException("assistant window did not receive focus");
    }

    private static ComputerControlSession open(Activity activity, String target) throws Exception {
        var opening = new CompletableFuture<ComputerControlSession>();
        var extension = ComputerControlExtensions.getInstance(activity);
        var params = new ComputerControlSession.Params.Builder(activity).setName("Alamos frames " + target)
                .setTargetPackageNames(List.of(target)).build();
        extension.requestSession(params, activity.getMainExecutor(), new ComputerControlSession.Callback() {
            @Override public void onSessionCreated(ComputerControlSession session) {
                if (!opening.complete(session)) session.close();
            }
            @Override public void onSessionCreationFailed(int code) {
                opening.completeExceptionally(new IllegalStateException("open code " + code));
            }
            @Override public void onSessionPending(IntentSender sender) {
                opening.completeExceptionally(new IllegalStateException("pending user consent"));
            }
            @Override public void onSessionClosed() {}
        });
        return opening.orTimeout(12, TimeUnit.SECONDS).get();
    }

    private static void awaitWindow(ComputerControlSession session, String target) {
        long end = SystemClock.elapsedRealtime() + 10000;
        do {
            var windows = session.getAccessibilityWindows();
            if (windows != null && windows.stream().anyMatch(w -> {
                var root = w == null ? null : w.getRoot();
                return root != null && target.equals(root.getPackageName())
                        && !root.findAccessibilityNodeInfosByText("Committed fixture frame").isEmpty();
            })) return;
            SystemClock.sleep(25);
        } while (SystemClock.elapsedRealtime() < end);
        throw new IllegalStateException("fixture window unavailable");
    }

    private static JSONObject capture(ComputerControlSession session, int lane, int index, LaneCheck check)
            throws Exception {
        var delivered = new CompletableFuture<Integer>();
        long[] callback = new long[1];
        long[] checked = new long[1];
        FrameMarker.Frame[] frame = new FrameMarker.Frame[1];
        long started = SystemClock.elapsedRealtimeNanos();
        var cancel = new CancellationSignal();
        session.requestScreenshot(Runnable::run, new OutcomeReceiver<Image, ComputerControlSession.ScreenshotException>() {
            @Override public void onResult(Image image) {
                callback[0] = SystemClock.elapsedRealtimeNanos();
                try {
                    var plane = image.getPlanes()[0];
                    frame[0] = FrameMarker.read(plane.getBuffer(), image.getWidth(), image.getHeight(),
                            plane.getRowStride(), plane.getPixelStride());
                } finally {
                    image.close();
                }
                checked[0] = SystemClock.elapsedRealtimeNanos();
                delivered.complete(-1);
            }
            @Override public void onError(ComputerControlSession.ScreenshotException error) {
                callback[0] = SystemClock.elapsedRealtimeNanos();
                delivered.complete(error.getErrorCode());
            }
        }, cancel);
        int code;
        try {
            code = delivered.get(10, TimeUnit.SECONDS);
        } finally {
            if (!delivered.isDone()) cancel.cancel();
        }
        var sample = new JSONObject().put("lane", lane).put("index", index).put("start_ns", started)
                .put("callback_ns", callback[0]).put("completed_ns", SystemClock.elapsedRealtimeNanos())
                .put("code", code);
        if (code != -1) return sample;
        sample.put("checked_ns", checked[0]).put("frame", check.check(frame[0]));
        if (frame[0] != null) sample.put("display", frame[0].display()).put("sequence", frame[0].sequence());
        return sample;
    }
}
