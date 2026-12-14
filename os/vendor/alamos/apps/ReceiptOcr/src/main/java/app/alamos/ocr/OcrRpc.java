package app.alamos.ocr;

import android.hardware.HardwareBuffer;
import com.google.protobuf.Empty;
import com.google.protobuf.StringValue;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.binder.ParcelableUtils;
import io.grpc.protobuf.lite.ProtoLiteUtils;

final class OcrRpc {
    static final String AUTHORITY = "app.alamos.ocr.frames";
    static final String PERMISSION = "app.alamos.agent.permission.READ_RECEIPT";
    static final String CALLER_PACKAGE = "app.alamos.agent";
    static final String PROVIDER_READ_METHOD = "read";
    static final String FRAME_EXTRA = "frame";
    static final String TEXT_RESULT = "text";
    static final String ERROR_RESULT = "error";
    static final int MAX_IN_FLIGHT = 2;
    static final long CLIENT_DEADLINE_SECONDS = 2;
    private static final String RPC_READ_METHOD = "Read";
    static final String SERVICE = "alamos.ReceiptOcr";
    static final Metadata.Key<HardwareBuffer> FRAME =
            ParcelableUtils.metadataKeyForImmutableType("frame-bin", HardwareBuffer.CREATOR);
    static final MethodDescriptor<Empty, StringValue> READ =
            MethodDescriptor.<Empty, StringValue>newBuilder()
                    .setType(MethodDescriptor.MethodType.UNARY)
                    .setFullMethodName(MethodDescriptor.generateFullMethodName(SERVICE, RPC_READ_METHOD))
                    .setRequestMarshaller(ProtoLiteUtils.marshaller(Empty.getDefaultInstance()))
                    .setResponseMarshaller(ProtoLiteUtils.marshaller(StringValue.getDefaultInstance()))
                    .build();
}
