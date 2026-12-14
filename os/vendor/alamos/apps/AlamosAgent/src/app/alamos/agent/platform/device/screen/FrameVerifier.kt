package app.alamos.agent.platform.device.screen

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.media.Image
import android.net.Uri
import android.os.Bundle
import app.alamos.agent.domain.executor.ImageProvider
import app.alamos.agent.domain.executor.ImageVerdict
import app.alamos.agent.domain.executor.StepContext
import app.alamos.agent.domain.orchestrator.ServiceImageCheck
import app.alamos.agent.domain.planner.read.LockScreen
import app.alamos.agent.domain.planner.read.Planning

internal class FrameAccess(val active: () -> Boolean, val allowed: () -> Boolean)

internal class FrameVerifiers(val shown: FrameVerifier, val pictures: DeviceFrameVerifier)

internal interface FrameVerifier {
    val provider: ImageProvider

    fun verify(image: Image, area: Rect, goal: String, context: StepContext?, access: FrameAccess, done: (ImageVerdict) -> Unit): Planning?

    fun text(image: Image, area: Rect, access: FrameAccess, done: (List<String>?) -> Unit): Planning? {
        done(null)
        return null
    }
}

internal class DeviceFrameVerifier(private val context: Context) : FrameVerifier {
    override val provider get() = ImageProvider.LOCAL

    override fun verify(image: Image, area: Rect, goal: String, context: StepContext?, access: FrameAccess, done: (ImageVerdict) -> Unit): Planning? {
        val lines = recognize(image, area, access)
        done(
            when {
                lines == null -> ImageVerdict.UNCERTAIN
                lines.any { it.trim() == goal } -> ImageVerdict.MATCH
                else -> ImageVerdict.MISMATCH
            },
        )
        return null
    }

    override fun text(image: Image, area: Rect, access: FrameAccess, done: (List<String>?) -> Unit): Planning? {
        done(recognize(image, area, access))
        return null
    }

    private fun recognize(image: Image, area: Rect, access: FrameAccess): List<String>? {
        val packages = context.packageManager
        val owner = packages.resolveContentProvider(AUTHORITY, 0)?.packageName
        if (owner != PACKAGE || packages.checkSignatures(context.packageName, owner) != PackageManager.SIGNATURE_MATCH)
            return null

        fun read(frame: HardwareBuffer): List<String>? {
            if (!access.allowed()) return null
            val extras = Bundle().apply { putParcelable(FRAME, frame) }
            val text = context.contentResolver.call(URI, READ, null, extras)?.getString(TEXT) ?: return null
            return text.lines().filter { it.isNotBlank() }.take(MAX_LINES)
        }
        if (area == Rect(0, 0, image.width, image.height)) image.hardwareBuffer?.use { frame ->
            if (frame.usage and HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE != 0L) return read(frame)
        }
        return image.withFrameBitmap(area, access.active) { pixels ->
            val shared = pixels.copy(Bitmap.Config.HARDWARE, false) ?: return@withFrameBitmap null
            try { shared.hardwareBuffer?.use(::read) } finally { shared.recycle() }
        }
    }

    private companion object {
        const val PACKAGE = "app.alamos.ocr"
        const val AUTHORITY = "app.alamos.ocr.frames"
        const val READ = "read"
        const val FRAME = "frame"
        const val TEXT = "text"
        const val MAX_LINES = 200
        val URI: Uri = Uri.parse("content://$AUTHORITY")
    }
}

internal class CloudFrameVerifier(
    private val remote: ServiceImageCheck,
    private val lock: LockScreen,
    private val cloudAllowed: () -> Boolean,
) : FrameVerifier {
    override val provider get() = ImageProvider.REMOTE

    override fun verify(image: Image, area: Rect, goal: String, context: StepContext?, access: FrameAccess, done: (ImageVerdict) -> Unit): Planning? {
        if (cloudAllowed() && !lock.shows() && access.allowed()) {
            val jpeg = image.withFrameBitmap(area, access.active) { pixels -> FrameJpeg.encode(pixels, access.active) }
            if (jpeg != null && cloudAllowed() && !lock.shows() && access.allowed()) return remote.verify(goal, jpeg, context) { verdict ->
                done(if (!cloudAllowed() || lock.shows()) ImageVerdict.UNCERTAIN else verdict)
            }
        }
        done(ImageVerdict.UNCERTAIN)
        return null
    }
}
