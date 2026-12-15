package app.alamos.agent.platform.device.screen

import app.alamos.agent.domain.executor.AppSearch
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Rect
import android.media.Image
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.alamos.agent.domain.command.DeviceKey
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.OrderOrPay
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Range
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.SwipeDirection
import app.alamos.agent.domain.executor.ActionResult
import app.alamos.agent.domain.executor.Deadline
import app.alamos.agent.domain.executor.ImageProvider
import app.alamos.agent.domain.executor.ImageSlots
import app.alamos.agent.domain.executor.ImageVerdict
import app.alamos.agent.domain.executor.HiddenScreen
import app.alamos.agent.domain.executor.StepContext
import app.alamos.agent.domain.executor.Touch
import app.alamos.agent.domain.executor.ScreenEvent
import app.alamos.agent.domain.executor.Watch
import com.android.extensions.computercontrol.ComputerControlSession
import app.alamos.agent.domain.planner.read.Planning
import app.alamos.agent.domain.planner.read.LockScreen
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class SessionScreen(
    private val session: ComputerControlSession,
    private val verifiers: FrameVerifiers,
    private val lock: LockScreen,
    private val microphoneGranted: () -> Boolean,
    private val allowRepairVision: () -> Boolean,
    private val handOver: ((ActionResult) -> Unit) -> Unit,
) : HiddenScreen, AutoCloseable {
    private val closed = AtomicBoolean()
    private val privateContent = AtomicBoolean()
    private val worker = Executors.newSingleThreadExecutor()
    private val pictures = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(1))
    private val handles = ElementHandles<AccessibilityNodeInfo>()
    @Volatile private var shownOn: Int? = null

    override val imageProvider: ImageProvider get() = verifiers.shown.provider

    override val display: Int? get() = shownOn

    override fun watch(changed: (ScreenEvent) -> Unit): Watch {
        session.setAccessibilityEventListener({ it.run() }) { changed(ScreenEvent(null)) }
        return Watch { session.clearAccessibilityEventListener() }
    }

    override fun read(app: PackageName?, done: (Screen?) -> Unit) = worker.execute {
        done(
            try {
                snapshot(app)
            } catch (_: RuntimeException) {
                null
            },
        )
    }

    override fun open(app: PackageName, done: (ActionResult) -> Unit) = attempt(done) {
        session.launchApplication(app.name)
        Diagnostic.launched(app, foregroundRoot()?.packageName?.toString()?.let(::PackageName), session.accessibilityWindows.orEmpty().filterNotNull())
        ActionResult.DONE
    }

    override fun show(done: (ActionResult) -> Unit) = handOver(done)

    override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) = attempt(done) {
        val node = node(element) ?: return@attempt ActionResult.FAILED
        val control = control(node) ?: node
        if (!mayOrderOrPay && ordersOrPays(control)) return@attempt ActionResult.REFUSED
        if (offers(control, CLICK) && control.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return@attempt ActionResult.DONE
        tapPosition(control)
    }

    override fun continueMicrophone(button: Element, done: (ActionResult) -> Unit) = attempt(done) {
        val target = node(button) ?: return@attempt ActionResult.FAILED
        if (!previewAllowed() || target.packageName?.toString() != "com.whatsapp" || !microphoneGranted() ||
            target.text?.toString() != "Continue" || !target.isEnabled || !target.isClickable ||
            target.viewIdResourceName?.let { it != "com.whatsapp:id/submit" } == true) return@attempt ActionResult.REFUSED
        result(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    override fun touch(element: Element, touch: Touch, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) = attempt(done) {
        val node = node(element) ?: return@attempt ActionResult.FAILED
        when (touch) {
            Touch.LongPress -> {
                val control = generateSequence(node) { it.parent }.firstOrNull { offers(it, LONG_CLICK) } ?: node
                if (!mayOrderOrPay && ordersOrPays(control)) return@attempt ActionResult.REFUSED
                if (offers(control, LONG_CLICK) && control.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return@attempt ActionResult.DONE
                at(control, HALF, HALF) { x, y -> session.longPress(x, y) }
            }
            Touch.DoubleTap -> {
                val control = control(node) ?: node
                if (!mayOrderOrPay && ordersOrPays(control)) return@attempt ActionResult.REFUSED
                at(control, HALF, HALF) { x, y ->
                    session.tap(x, y)
                    session.tap(x, y)
                }
            }
            is Touch.Swipe -> swipe(node, touch.toward)
            is Touch.Drag -> {
                val target = node(touch.to) ?: return@attempt ActionResult.FAILED
                if (!mayOrderOrPay && (ordersOrPays(node) || ordersOrPays(target))) return@attempt ActionResult.REFUSED
                if (offers(node, DRAG_START) && offers(target, DRAG_DROP) &&
                    node.performAction(DRAG_START.id) && target.performAction(DRAG_DROP.id)) return@attempt ActionResult.DONE
                drag(node, target)
            }
            is Touch.Level -> {
                val control = generateSequence(node) { it.parent }.firstOrNull { it.rangeInfo != null } ?: return@attempt ActionResult.FAILED
                if (!mayOrderOrPay && ordersOrPays(control)) return@attempt ActionResult.REFUSED
                val range = control.rangeInfo
                val arguments = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, touch.level.toFloat()) }
                if (offers(control, SET_PROGRESS) && control.performAction(SET_PROGRESS.id, arguments)) return@attempt ActionResult.DONE
                if (range.max <= range.min) return@attempt ActionResult.FAILED
                val fraction = ((touch.level - range.min) / (range.max - range.min)).coerceIn(0f, 1f)
                val bounds = Rect().also(control::getBoundsInScreen)
                if (bounds.width() >= bounds.height()) at(control, fraction, HALF) { x, y -> session.tap(x, y) }
                else at(control, HALF, 1f - fraction) { x, y -> session.tap(x, y) }
            }
        }
    }

    private fun searchInput(node: AccessibilityNodeInfo): Boolean {
        val name = node.viewIdResourceName?.substringAfterLast('/') ?: return false
        return name == "search" || name.endsWith("search_input") || name.endsWith("search_field") || name.endsWith("search_src_text")
    }

    override fun submitSearch(app: PackageName, query: String, done: (ActionResult) -> Unit) = attempt(done) {
        val field = foregroundRoot()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return@attempt ActionResult.FAILED
        if (field.packageName?.toString() != app.name || !field.isEnabled || !field.isVisibleToUser ||
            !field.isEditable || field.isPassword || !field.isFocused || field.text?.toString() != query ||
            !(searchInput(field) || AppSearch.searchHint(field.hintText?.toString())) ||
            !offers(field, IME_ENTER)) return@attempt ActionResult.REFUSED
        result(field.performAction(IME_ENTER.id))
    }

    override fun press(app: PackageName, key: DeviceKey, done: (ActionResult) -> Unit) = attempt(done) {
        val root = foregroundRoot()?.takeIf { it.packageName?.toString() == app.name } ?: return@attempt ActionResult.FAILED
        when (key) {
            DeviceKey.BACK -> {
                session.performAction(ComputerControlSession.ACTION_GO_BACK)
                ActionResult.DONE
            }
            DeviceKey.ENTER -> {
                val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable && offers(it, IME_ENTER) }
                    ?: return@attempt ActionResult.FAILED
                result(field.performAction(IME_ENTER.id))
            }
        }
    }

    private fun swipe(node: AccessibilityNodeInfo, toward: SwipeDirection): ActionResult {
        val action = when (toward) {
            SwipeDirection.UP -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
            SwipeDirection.DOWN -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
            SwipeDirection.LEFT -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
            SwipeDirection.RIGHT -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
        }
        val container = generateSequence(node) { it.parent }.firstOrNull { it.isScrollable } ?: node
        if (offers(container, action) && container.performAction(action.id)) return ActionResult.DONE
        val (from, to) = when (toward) {
            SwipeDirection.UP -> (HALF to FAR) to (HALF to NEAR)
            SwipeDirection.DOWN -> (HALF to NEAR) to (HALF to FAR)
            SwipeDirection.LEFT -> (FAR to HALF) to (NEAR to HALF)
            SwipeDirection.RIGHT -> (NEAR to HALF) to (FAR to HALF)
        }
        val bounds = visibleBounds(container) ?: return ActionResult.FAILED
        session.swipe(point(bounds.left, bounds.width(), from.first), point(bounds.top, bounds.height(), from.second),
            point(bounds.left, bounds.width(), to.first), point(bounds.top, bounds.height(), to.second))
        return ActionResult.DONE
    }

    private fun drag(node: AccessibilityNodeInfo, target: AccessibilityNodeInfo): ActionResult {
        val from = visibleBounds(node) ?: return ActionResult.FAILED
        val to = visibleBounds(target) ?: return ActionResult.FAILED
        session.swipe(from.centerX(), from.centerY(), to.centerX(), to.centerY())
        return ActionResult.DONE
    }

    private inline fun at(node: AccessibilityNodeInfo, x: Float, y: Float, act: (Int, Int) -> Unit): ActionResult {
        val bounds = visibleBounds(node) ?: return ActionResult.FAILED
        act(point(bounds.left, bounds.width(), x), point(bounds.top, bounds.height(), y))
        return ActionResult.DONE
    }

    private fun visibleBounds(node: AccessibilityNodeInfo): Rect? =
        Rect().also(node::getBoundsInScreen).takeUnless { it.isEmpty || it.left < 0 || it.top < 0 }

    private fun point(start: Int, length: Int, fraction: Float) = start + Math.round(length * fraction).coerceIn(0, maxOf(0, length - 1))

    private fun offers(node: AccessibilityNodeInfo, action: AccessibilityNodeInfo.AccessibilityAction) =
        node.isEnabled && action in node.actionList

    override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = attempt(done) {
        val root = foregroundRoot()?.takeIf { it.packageName?.toString() == app.name } ?: return@attempt ActionResult.FAILED
        val container = tree(root).filter {
            it.packageName?.toString() == app.name && it.isVisibleToUser && it.isEnabled && it.isScrollable
        }.singleOrNull() ?: return@attempt ActionResult.FAILED
        val action = when (direction) {
            ScrollDirection.FORWARD -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD
            ScrollDirection.BACKWARD -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD
        }
        result(action in container.actionList && container.performAction(action.id))
    }

    override fun type(element: Element, text: String, done: (ActionResult) -> Unit) = attempt(done) {
        val field = node(element)?.takeIf { it.isEditable } ?: return@attempt ActionResult.FAILED
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        result(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
    }

    override fun verifyShown(app: PackageName, goal: String, context: StepContext?, done: (ImageVerdict) -> Unit): Deadline =
        frame(app, { it }, ImageVerdict.UNCERTAIN, done) { image, area, access, finish ->
            verifiers.shown.verify(image, area, goal, context, access, finish)
        }

    override fun readImage(app: PackageName, image: Element, done: (List<String>?) -> Unit): Deadline =
        frame(app, imageArea(image), null, done) { frame, area, access, finish ->
            verifiers.pictures.text(frame, area, access, finish)
        }

    override fun verifyImage(app: PackageName, image: Element, goal: String, done: (ImageVerdict) -> Unit): Deadline =
        frame(app, imageArea(image), ImageVerdict.UNCERTAIN, done) { frame, area, access, finish ->
            verifiers.pictures.verify(frame, area, goal, null, access, finish)
        }

    override fun repairVisionAllowed() = previewAllowed() && allowRepairVision()

    override fun repairFrame(app: PackageName, done: (String?) -> Unit): Deadline =
        captureDecision(app, ::repairVisionAllowed, done)

    override fun decisionFrame(app: PackageName, done: (String?) -> Unit): Deadline =
        captureDecision(app, { imageProvider == ImageProvider.REMOTE && previewAllowed() }, done)

    private fun captureDecision(app: PackageName, allowed: () -> Boolean, done: (String?) -> Unit): Deadline {
        if (!allowed()) {
            done(null)
            return Deadline {}
        }
        return frame<String?>(app, { it }, null, done, retryCapture = true) { image, area, access, finish ->
            fun active() = access.active() && allowed()
            val jpeg = image.withFrameBitmap(area, ::active) { FrameJpeg.encode(it, ::active) }
            finish(jpeg?.takeIf { active() && access.allowed() })
            null
        }
    }

    fun blockPreviews() {
        privateContent.set(true)
    }

    internal fun previewAllowed() = !privateContent.get() && !closed.get() && !lock.shows()

    override fun stepThumbnail(app: PackageName): ByteArray? = thumbnail(app, null)

    override fun tapThumbnail(app: PackageName, element: Element): ByteArray? = thumbnail(app, element)

    private fun thumbnail(app: PackageName, target: Element?): ByteArray? {
        if (!previewAllowed()) return null
        val ready = CountDownLatch(1)
        val result = AtomicReference<ByteArray?>()
        val capture = frame<ByteArray?>(app, { it }, null, { jpeg ->
            result.set(jpeg)
            ready.countDown()
        }, retryCapture = target == null) { image, area, access, finish ->
            val bytes = image.withFrameBitmap(area, access.active, maxEdge = THUMBNAIL_EDGE) { pixels ->
                if (target != null) {
                    val node = node(target) ?: return@withFrameBitmap null
                    val button = control(node) ?: node
                    val bounds = visibleBounds(button) ?: return@withFrameBitmap null
                    if (!bounds.intersect(area)) return@withFrameBitmap null
                    val sx = pixels.width.toFloat() / area.width()
                    val sy = pixels.height.toFloat() / area.height()
                    bounds.offset(-area.left, -area.top)
                    val box = RectF(bounds.left * sx, bounds.top * sy, bounds.right * sx, bounds.bottom * sy)
                    val canvas = Canvas(pixels)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
                    paint.strokeWidth = 5f
                    paint.color = 0x99000000.toInt()
                    canvas.drawRoundRect(box, 5f, 5f, paint)
                    paint.strokeWidth = 2.5f
                    paint.color = 0xff43ebff.toInt()
                    canvas.drawRoundRect(box, 5f, 5f, paint)
                    if (!offers(button, CLICK) && area.contains(visibleBounds(button) ?: return@withFrameBitmap null)) {
                        paint.style = Paint.Style.FILL
                        canvas.drawCircle(point(bounds.left, bounds.width(), HALF) * sx,
                            point(bounds.top, bounds.height(), HALF) * sy, 4f, paint)
                    }
                }
                val stream = ByteArrayOutputStream()
                if (pixels.compress(Bitmap.CompressFormat.JPEG, 72, stream) && stream.size() <= THUMBNAIL_BYTES)
                    stream.toByteArray() else null
            }
            finish(bytes?.takeIf { previewAllowed() })
            null
        }
        return try {
            if (ready.await(THUMBNAIL_WAIT_MS, TimeUnit.MILLISECONDS) && previewAllowed()) result.get() else null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } finally {
            capture.cancel()
        }
    }

    private fun imageArea(image: Element): (Rect) -> Rect? = { window ->
        val bounds = Rect()
        node(image)?.getBoundsInScreen(bounds)
        if (bounds.intersect(window)) Rect(bounds) else null
    }

    private fun <T> frame(
        app: PackageName,
        areaOf: (Rect) -> Rect?,
        uncertain: T,
        done: (T) -> Unit,
        retryCapture: Boolean = false,
        request: (Image, Rect, FrameAccess, (T) -> Unit) -> Planning?,
    ): Deadline {
        val check = FrameCheck(app, areaOf, uncertain, done, retryCapture, request)
        check.start()
        return Deadline { check.cancel() }
    }

    private inner class FrameCheck<T>(
        private val app: PackageName,
        private val areaOf: (Rect) -> Rect?,
        private val uncertain: T,
        private val done: (T) -> Unit,
        private val retryCapture: Boolean,
        private val request: (Image, Rect, FrameAccess, (T) -> Unit) -> Planning?,
    ) {
        private val ended = AtomicBoolean()
        private val work = AtomicReference<Future<*>?>()
        private val call = AtomicReference<Planning?>()
        private val timer = AtomicReference<Future<*>?>()

        private var captureAttempt = 0
        private val retry = AtomicReference<Future<*>?>()

        fun start() {
            timer.set(clock.schedule({ finish(uncertain, interrupt = true) }, FRAME_TIMEOUT_MS, TimeUnit.MILLISECONDS))
            enqueue()
        }

        private fun enqueue() {
            if (ended.get()) return
            try {
                val task = pictures.submit { capture() }
                work.set(task)
                if (ended.get()) task.cancel(true)
            } catch (_: RejectedExecutionException) {
                finish(uncertain)
            }
        }

        private fun capture() {
            if (ended.get()) return
            if (!frameSlots.tryAcquire()) return busy()
            try {
                val area = captureArea(app)?.let(areaOf) ?: return finish(uncertain)
                val image = session.screenshot ?: return busy()
                image.use {
                    fun active() = !ended.get() && !closed.get()
                    fun allowed() = active() && captureArea(app)?.let(areaOf) == area
                    if (!allowed()) return finish(uncertain)
                    val pending = request(it, area, FrameAccess(::active, ::allowed)) { value ->
                        val fresh = value != uncertain && runCatching { allowed() }.getOrDefault(false)
                        finish(if (fresh) value else uncertain)
                    }
                    call.set(pending)
                    if (ended.get()) call.getAndSet(null)?.cancel()
                }
            } catch (_: RuntimeException) {
                finish(uncertain)
            } finally {
                frameSlots.release()
            }
        }

        private fun busy() {
            if (!retryCapture || ended.get() || !previewAllowed() || captureAttempt >= MAX_CAPTURE_RETRIES) {
                return finish(uncertain)
            }
            val delay = CAPTURE_RETRY_MS shl captureAttempt++
            retry.set(clock.schedule(::enqueue, delay, TimeUnit.MILLISECONDS))
            if (ended.get()) retry.getAndSet(null)?.cancel(false)
        }

        private fun finish(value: T, interrupt: Boolean = false) {
            if (!ended.compareAndSet(false, true)) return
            try {
                release(interrupt)
            } finally { done(value) }
        }

        fun cancel() {
            if (ended.compareAndSet(false, true)) release(true)
        }

        private fun release(interrupt: Boolean) {
            retry.getAndSet(null)?.cancel(false)
            timer.getAndSet(null)?.cancel(false)
            if (interrupt) work.getAndSet(null)?.cancel(true)
            call.getAndSet(null)?.cancel()
        }
    }

    private fun foregroundRoot() = session.accessibilityWindows.orEmpty()
        .firstOrNull { it?.type == AccessibilityWindowInfo.TYPE_APPLICATION }?.also { shownOn = it.displayId }?.root

    private fun captureArea(app: PackageName): Rect? {
        val windows = session.accessibilityWindows.orEmpty().filterNotNull()
        val window = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?: return null.also { Diagnostic.frame("no application window", app, windows) }
        val root = window.root ?: return null.also { Diagnostic.frame("window root is null", app, windows) }
        if (root.packageName?.toString() != app.name) return null.also { Diagnostic.frame("window root is another app", app, windows) }
        val area = Rect().also(root::getBoundsInScreen)
        if (area.isEmpty) return null.also { Diagnostic.frame("window has no area", app, windows) }
        for (other in windows) {
            if (other.id != window.id && Rect.intersects(area, Rect().also(other::getBoundsInScreen)))
                return null.also { Diagnostic.frame("window is covered", app, windows) }
        }
        if (tree(root).any { it.isVisibleToUser && (it.isPassword || it.packageName?.toString() != app.name) })
            return null.also { Diagnostic.frame("window shows a password or another app", app, windows) }
        return area
    }

    override fun close() {
        closed.set(true)
        pictures.shutdownNow()
        worker.shutdown()
    }

    private fun attempt(done: (ActionResult) -> Unit, action: () -> ActionResult) = worker.execute {
        done(
            try {
                if (closed.get()) ActionResult.FAILED else action()
            } catch (_: RuntimeException) {
                ActionResult.FAILED
            },
        )
    }

    private fun result(accepted: Boolean) = if (accepted) ActionResult.DONE else ActionResult.FAILED

    private fun tapPosition(control: AccessibilityNodeInfo) = at(control, HALF, HALF) { x, y -> session.tap(x, y) }

    private fun ordersOrPays(control: AccessibilityNodeInfo) = tree(control).any { node ->
        listOfNotNull(node.text?.toString(), node.contentDescription?.toString(), node.viewIdResourceName)
            .any(OrderOrPay::named)
    }

    private fun node(element: Element): AccessibilityNodeInfo? = handles.shown[element.handle]?.takeIf { node ->
        node.refresh() && node.packageName == foregroundRoot()?.packageName && element(element.handle, node).let { it.role == element.role && it.label == element.label }
    }

    private fun snapshot(app: PackageName?): Screen {
        val root = foregroundRoot()
        val foreground = root?.packageName?.toString()?.let(::PackageName)
        if (root == null || foreground == null || (app != null && foreground != app)) {
            handles.clear()
            Diagnostic.noWindow(app, foreground, session.accessibilityWindows.orEmpty().filterNotNull())
            return Screen(foreground, emptyList())
        }
        val shown = tree(root).filter { it.isVisibleToUser && it.packageName?.toString() == foreground.name }
        return Screen(foreground, handles.take(shown).map { (handle, node) -> element(handle, node) })
    }

    private fun element(handle: Int, node: AccessibilityNodeInfo): Element {
        val toggle = toggle(node)
        val bounds = if (node.packageName?.toString() == "com.whatsapp")
            Rect().also(node::getBoundsInScreen) else null
        return Element(
            searchInput = searchInput(node),
            verticalCenter = bounds?.centerY(),
            height = bounds?.height(),
            handle = handle,
            role = role(node, toggle),
            flags = flags(node, toggle),
            text = if (node.isPassword || node.isShowingHintText) null else node.text?.toString(),
            description = node.contentDescription?.toString(),
            hint = node.hintText?.toString(),
            childLabels = if (node.isClickable && node.text == null && node.contentDescription == null) childLabels(node) else emptyList(),
            range = node.rangeInfo?.let { Range(it.current, it.min, it.max) },
            name = if (node.isEditable) node.labeledBy?.let { it.text ?: it.contentDescription }?.toString() else null,
        )
    }

    private fun toggle(node: AccessibilityNodeInfo): AccessibilityNodeInfo? = when {
        node.isCheckable -> node
        node.isClickable -> tree(node).drop(1).filter { it.isCheckable }.singleOrNull()
        else -> null
    }

    private fun role(node: AccessibilityNodeInfo, toggle: AccessibilityNodeInfo?): Role {
        val kind = node.className?.toString()
        return when {
            node.isEditable -> Role.EDIT
            toggle != null -> Role.CHK
            kind in WidgetName.BUTTONS -> Role.BTN
            kind == WidgetName.IMAGE && node.text == null -> Role.IMG
            node.isClickable -> Role.ITEM
            else -> Role.TXT
        }
    }

    @Suppress("DEPRECATION")
    private fun flags(node: AccessibilityNodeInfo, toggle: AccessibilityNodeInfo?): Set<Flag> = buildSet {
        if (node.isClickable || CLICK in node.actionList) add(Flag.TAP)
        if (node.isLongClickable || LONG_CLICK in node.actionList) add(Flag.LONG)
        if (toggle != null) add(if (toggle.isChecked) Flag.ON else Flag.OFF)
        if (node.isSelected) add(Flag.SELECTED)
        if (node.isFocused) add(Flag.FOCUSED)
        if (!node.isEnabled) add(Flag.DISABLED)
        if (node.isScrollable) add(Flag.SCROLL)
        if (node.isPassword) add(Flag.PASSWORD)
    }

    private fun childLabels(node: AccessibilityNodeInfo): List<String> = tree(node).drop(1)
        .filter { it.isVisibleToUser && it.packageName == node.packageName }
        .mapNotNull { child -> (if (child.isPassword) null else child.text ?: child.contentDescription)?.toString() }
        .toList()

    private fun control(node: AccessibilityNodeInfo) =
        generateSequence(node) { it.parent }.firstOrNull { it.isClickable || CLICK in it.actionList }

    private fun tree(root: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        val pending = ArrayDeque(listOf(root))
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            yield(node)
            for (index in 0 until node.childCount) node.getChild(index)?.let(pending::addLast)
        }
    }

    private companion object {
        const val THUMBNAIL_EDGE = 480
        const val THUMBNAIL_BYTES = 64 * 1024
        const val THUMBNAIL_WAIT_MS = 400L
        const val MAX_CAPTURE_RETRIES = 3
        const val CAPTURE_RETRY_MS = 100L
        const val FRAME_TIMEOUT_MS = 2_000L
        const val HALF = 0.5f
        const val NEAR = 0.2f
        const val FAR = 0.8f
        val CLICK: AccessibilityNodeInfo.AccessibilityAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK
        val LONG_CLICK: AccessibilityNodeInfo.AccessibilityAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK
        val SET_PROGRESS: AccessibilityNodeInfo.AccessibilityAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS
        val IME_ENTER: AccessibilityNodeInfo.AccessibilityAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER
        val DRAG_START: AccessibilityNodeInfo.AccessibilityAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_DRAG_START
        val DRAG_DROP: AccessibilityNodeInfo.AccessibilityAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_DRAG_DROP
        val frameSlots = Semaphore(ImageSlots.CAPACITY)
        val clock = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
    }
}

private object Diagnostic {
    private const val TAG = "AlamosScreen"
    private const val FIRST = 20
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun noWindow(app: PackageName?, foreground: PackageName?, windows: List<AccessibilityWindowInfo>) =
        write("no window: read for $app while $foreground is in front; ${describe(windows)}")

    fun frame(reason: String, app: PackageName, windows: List<AccessibilityWindowInfo>) =
        write("picture skipped: $reason for $app; ${describe(windows)}")

    fun launched(app: PackageName, foreground: PackageName?, windows: List<AccessibilityWindowInfo>) =
        write("opened $app while $foreground is in front; ${describe(windows)}")

    private fun write(line: String) {
        val key = line.substringBefore(" windows=")
        val count = (seen[key] ?: 0) + 1
        seen[key] = count
        if (count <= FIRST || count % 100 == 0) Log.w(TAG, "$line (#$count)")
    }

    private fun describe(windows: List<AccessibilityWindowInfo>): String {
        if (windows.isEmpty()) return "windows=0"
        return windows.joinToString(prefix = "windows=${windows.size} ", separator = " | ") { window ->
            val root = runCatching { window.root }.getOrNull()
            val bounds = Rect().also(window::getBoundsInScreen)
            "id=${window.id} type=${window.type} display=${window.displayId} active=${window.isActive} " +
                "focused=${window.isFocused} root=${root != null} app=${root?.packageName} bounds=$bounds"
        }
    }
}

internal object WidgetName {
    const val IMAGE = "android.widget.ImageView"
    val BUTTONS = setOf("android.widget.Button", "android.widget.ImageButton")
}
