package app.alamos.ocr;

import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.IBinder;
import android.util.Log;
import com.google.android.gms.tasks.Task;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.google.protobuf.StringValue;
import io.grpc.*;
import io.grpc.binder.*;
import io.grpc.stub.ServerCalls;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.util.concurrent.ScheduledThreadPoolExecutor;

public final class OcrService extends Service implements ServerInterceptor {
    private static final Context.Key<HardwareBuffer> FRAME = Context.key(OcrRpc.FRAME_EXTRA);
    private static final long MAX_PIXELS = 8_000_000L;
    private static final int MAX_TEXT_LENGTH = 32_000;
    private static final long WORK_DEADLINE_MILLIS = 5_000;
    private static final RecognitionSlots SLOTS = createSlots();

    private static RecognitionSlots createSlots() {
        ScheduledThreadPoolExecutor watchdog = new ScheduledThreadPoolExecutor(1);
        watchdog.setRemoveOnCancelPolicy(true);
        // ML Kit does not expose cancellation for process(). Restart this process
        // if the task still holds a slot at the hard deadline.
        return new RecognitionSlots(OcrRpc.MAX_IN_FLIGHT, watchdog, WORK_DEADLINE_MILLIS, () -> {
            Log.e("ReceiptOcr", "Recognition stalled. Restarting the recognition process.");
            android.os.Process.killProcess(android.os.Process.myPid());
        });
    }

    private final IBinderReceiver receiver = new IBinderReceiver();
    private Server server;
    private TextRecognizer recognizer;

    @Override public void onCreate() {
        super.onCreate();
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        ServerServiceDefinition service = ServerServiceDefinition.builder(OcrRpc.SERVICE)
                .addMethod(OcrRpc.READ, ServerCalls.asyncUnaryCall((request, reply) -> read(reply)))
                .build();
        try {
            server = BinderServerBuilder.forAddress(AndroidComponentAddress.forContext(this), receiver)
                    .inboundParcelablePolicy(InboundParcelablePolicy.newBuilder()
                            .setAcceptParcelableMetadataValues(true).build())
                    .addService(ServerInterceptors.intercept(service, this)).build().start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override public <I,O> ServerCall.Listener<I> interceptCall(ServerCall<I,O> call,
            Metadata headers, ServerCallHandler<I,O> next) {
        HardwareBuffer frame = headers.get(OcrRpc.FRAME);
        if (frame == null) {
            call.close(Status.INVALID_ARGUMENT, new Metadata());
            return new ServerCall.Listener<I>() {};
        }
        ServerCall.Listener<I> listener = Contexts.interceptCall(
                Context.current().withValue(FRAME, frame), call, headers, next);
        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<I>(listener) {
            @Override public void onComplete() { try { super.onComplete(); } finally { frame.close(); } }
            @Override public void onCancel() { try { super.onCancel(); } finally { frame.close(); } }
        };
    }

    private void read(StreamObserver<StringValue> reply) {
        Context context = Context.current();
        if (context.isCancelled()) return;
        HardwareBuffer frame = FRAME.get();
        if ((long) frame.getWidth() * frame.getHeight() > MAX_PIXELS) {
            reply.onError(Status.INVALID_ARGUMENT.asRuntimeException());
            return;
        }
        RecognitionSlots.Slot slot = SLOTS.tryStart();
        if (slot == null) {
            reply.onError(Status.RESOURCE_EXHAUSTED.asRuntimeException());
            return;
        }

        Bitmap bitmap = null;
        boolean submitted = false;
        try {
            Bitmap hardware = Bitmap.wrapHardwareBuffer(frame, null);
            if (hardware == null) {
                reply.onError(Status.INVALID_ARGUMENT.asRuntimeException());
                return;
            }
            try {
                bitmap = hardware.copy(Bitmap.Config.ARGB_8888, false);
            } finally {
                hardware.recycle();
            }
            if (bitmap == null) {
                reply.onError(Status.UNAVAILABLE.asRuntimeException());
                return;
            }
            if (context.isCancelled()) return;
            Bitmap input = bitmap;
            Task<Text> task = recognizer.process(InputImage.fromBitmap(input, 0));
            submitted = true;
            task.addOnCompleteListener(Runnable::run, result -> {
                if (slot.finish(input::recycle) && !context.isCancelled()) {
                    reply(result, reply);
                }
            });
        } catch (RuntimeException e) {
            if (!context.isCancelled()) reply.onError(Status.UNAVAILABLE.asRuntimeException());
        } finally {
            if (!submitted) {
                Bitmap unusedInput = bitmap;
                slot.finish(() -> {
                    if (unusedInput != null) unusedInput.recycle();
                });
            }
        }
    }

    private static void reply(Task<Text> task, StreamObserver<StringValue> reply) {
        if (!task.isSuccessful()) {
            Status status = task.isCanceled() ? Status.CANCELLED : Status.UNAVAILABLE;
            reply.onError(status.asRuntimeException());
            return;
        }
        String text = task.getResult().getText();
        if (text.length() > MAX_TEXT_LENGTH) {
            reply.onError(Status.RESOURCE_EXHAUSTED.asRuntimeException());
            return;
        }
        reply.onNext(StringValue.of(text));
        reply.onCompleted();
    }

    @Override public IBinder onBind(Intent intent) { return receiver.get(); }
    @Override public void onDestroy() {
        server.shutdownNow();
        recognizer.close();
        super.onDestroy();
    }
}
