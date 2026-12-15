package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.DeviceKey
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScreenName
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.SwipeDirection

internal data class ScreenEvent(val source: Int?)

internal fun interface Watch {
    fun close()
}

internal enum class ActionResult { DONE, FAILED, REFUSED }

internal enum class ImageVerdict { MATCH, MISMATCH, UNCERTAIN }

internal enum class ImageProvider { LOCAL, REMOTE }

internal sealed interface Touch {
    data object LongPress : Touch

    data object DoubleTap : Touch

    data class Swipe(val toward: SwipeDirection) : Touch

    data class Drag(val to: Element) : Touch

    data class Level(val level: Int) : Touch
}

internal fun interface HiddenScreens {
    fun screen(name: ScreenName): HiddenScreen
}

internal data class StepContext(val app: PackageName, val task: String, val purpose: String)

internal interface HiddenScreen {
    val imageProvider: ImageProvider get() = ImageProvider.LOCAL

    val display: Int? get() = null

    fun watch(changed: (ScreenEvent) -> Unit): Watch

    fun read(app: PackageName? = null, done: (Screen?) -> Unit)

    fun verifyShown(app: PackageName, goal: String, context: StepContext?, done: (ImageVerdict) -> Unit): Deadline {
        done(ImageVerdict.UNCERTAIN)
        return Deadline {}
    }

    fun readImage(app: PackageName, image: Element, done: (List<String>?) -> Unit): Deadline {
        done(null)
        return Deadline {}
    }

    fun verifyImage(app: PackageName, image: Element, goal: String, done: (ImageVerdict) -> Unit): Deadline {
        done(ImageVerdict.UNCERTAIN)
        return Deadline {}
    }

    fun decisionFrame(app: PackageName, done: (String?) -> Unit): Deadline {
        done(null)
        return Deadline {}
    }

    fun repairVisionAllowed(): Boolean = false

    fun repairFrame(app: PackageName, done: (String?) -> Unit): Deadline = decisionFrame(app, done)

    fun tapThumbnail(app: PackageName, element: Element): ByteArray? = null

    fun stepThumbnail(app: PackageName): ByteArray? = null

    fun open(app: PackageName, done: (ActionResult) -> Unit)

    fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit)

    fun continueMicrophone(button: Element, done: (ActionResult) -> Unit) = done(ActionResult.REFUSED)

    fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit)

    fun type(element: Element, text: String, done: (ActionResult) -> Unit)

    fun touch(element: Element, touch: Touch, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

    fun submitSearch(app: PackageName, query: String, done: (ActionResult) -> Unit) = done(ActionResult.REFUSED)

    fun press(app: PackageName, key: DeviceKey, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

    fun show(done: (ActionResult) -> Unit) = done(ActionResult.FAILED)
}
