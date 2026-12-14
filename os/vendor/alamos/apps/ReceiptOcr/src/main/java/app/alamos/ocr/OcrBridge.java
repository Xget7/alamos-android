package app.alamos.ocr;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.hardware.HardwareBuffer;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import com.google.protobuf.Empty;
import io.grpc.*;
import io.grpc.binder.*;
import io.grpc.stub.ClientCalls;
import io.grpc.stub.MetadataUtils;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public final class OcrBridge extends ContentProvider {
    private final Semaphore capacity = new Semaphore(OcrRpc.MAX_IN_FLIGHT);
    private ManagedChannel channel;
    @Override public boolean onCreate() {
        android.content.Context app = getContext();
        channel = BinderChannelBuilder.forAddress(
                AndroidComponentAddress.forLocalComponent(app, OcrService.class), app)
                .idleTimeout(30, TimeUnit.SECONDS).build();
        return true;
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        android.content.Context app = getContext();
        int caller = Binder.getCallingUid();
        if (caller != android.os.Process.myUid()) {
            app.enforceCallingPermission(OcrRpc.PERMISSION, "Receipt OCR");
            if (!OcrRpc.CALLER_PACKAGE.equals(getCallingPackage()) ||
                    app.getPackageManager().checkSignatures(caller, android.os.Process.myUid())
                            != PackageManager.SIGNATURE_MATCH) {
                throw new SecurityException("Unexpected receipt caller");
            }
        }
        if (!OcrRpc.PROVIDER_READ_METHOD.equals(method) || extras == null) throw new IllegalArgumentException();
        try (HardwareBuffer frame = extras.getParcelable(OcrRpc.FRAME_EXTRA)) {
            if (frame == null) throw new IllegalArgumentException();
            Bundle result = new Bundle();
            if (!capacity.tryAcquire()) {
                result.putString(OcrRpc.ERROR_RESULT, Status.Code.RESOURCE_EXHAUSTED.name());
                return result;
            }
            try {
                Metadata headers = new Metadata();
                headers.put(OcrRpc.FRAME, frame);
                Channel call = ClientInterceptors.intercept(channel,
                        MetadataUtils.newAttachHeadersInterceptor(headers));
                result.putString(OcrRpc.TEXT_RESULT, ClientCalls.blockingUnaryCall(call, OcrRpc.READ,
                        CallOptions.DEFAULT.withDeadlineAfter(OcrRpc.CLIENT_DEADLINE_SECONDS,
                                TimeUnit.SECONDS),
                        Empty.getDefaultInstance()).getValue());
            } catch (StatusRuntimeException e) {
                result.putString(OcrRpc.ERROR_RESULT, e.getStatus().getCode().name());
            } finally {
                capacity.release();
            }
            return result;
        }
    }

    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o) { throw new UnsupportedOperationException(); }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u,ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u,String s,String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u,ContentValues v,String s,String[] a) { throw new UnsupportedOperationException(); }
}
