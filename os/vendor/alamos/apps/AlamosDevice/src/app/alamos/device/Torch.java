package app.alamos.device;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;

import app.alamos.functions.Failure;
import app.alamos.functions.Reply;

public final class Torch {
    private static final String NO_CAMERA = "This device has no camera service.";
    private static final String NO_FLASH = "This device has no flash unit.";
    private static final String CAMERA_FAILED = "The camera service did not answer.";
    private static final String TORCH_REFUSED = "The camera did not accept the torch change.";

    private Torch() {
    }

    static Reply setFlashlightOn(Context context, boolean on) throws Failure {
        CameraManager cameras = cameras(context);
        try {
            cameras.setTorchMode(flashId(cameras), on);
        } catch (CameraAccessException error) {
            throw Failure.failed(TORCH_REFUSED);
        }
        return Reply.of().put(Names.FLASHLIGHT, on);
    }

    private static CameraManager cameras(Context context) throws Failure {
        CameraManager cameras = context.getSystemService(CameraManager.class);
        if (cameras == null) throw Failure.unavailable(NO_CAMERA);
        return cameras;
    }

    private static String flashId(CameraManager cameras) throws Failure {
        for (String id : cameraIds(cameras)) {
            if (hasFlash(cameras, id)) return id;
        }
        throw Failure.unavailable(NO_FLASH);
    }

    private static String[] cameraIds(CameraManager cameras) throws Failure {
        try {
            return cameras.getCameraIdList();
        } catch (CameraAccessException error) {
            throw Failure.unavailable(CAMERA_FAILED);
        }
    }

    private static boolean hasFlash(CameraManager cameras, String id) throws Failure {
        try {
            Boolean flash = cameras.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            return Boolean.TRUE.equals(flash);
        } catch (CameraAccessException error) {
            throw Failure.unavailable(CAMERA_FAILED);
        }
    }
}
