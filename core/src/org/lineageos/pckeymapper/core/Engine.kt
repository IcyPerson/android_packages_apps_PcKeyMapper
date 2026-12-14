package org.lineageos.pckeymapper.core

import kotlin.math.hypot

enum class TouchAction { DOWN, MOVE, UP }

/** A finger, as a fraction of the game window. */
data class TouchPoint(val id: Int, val x: Float, val y: Float)

/**
 * One step of the touch stream. [pointers] is every finger down at that moment, the one that goes up
 * included (the way Android's POINTER_UP lists it), in pointer id order.
 */
data class TouchFrame(val action: TouchAction, val pointerId: Int, val pointers: List<TouchPoint>)

/** The fingers that are down. Ids stay the same from down to up. */
class TouchSurface(private val onFrame: (TouchFrame) -> Unit) {
    private val points = sortedMapOf<Int, TouchPoint>()

    fun isDown(id: Int): Boolean = points.containsKey(id)

    fun down(id: Int, x: Float, y: Float) {
        if (isDown(id)) return
        points[id] = TouchPoint(id, x, y)
        onFrame(TouchFrame(TouchAction.DOWN, id, points.values.toList()))
    }

    fun move(id: Int, x: Float, y: Float) {
        if (!isDown(id)) return
        points[id] = TouchPoint(id, x, y)
        onFrame(TouchFrame(TouchAction.MOVE, id, points.values.toList()))
    }

    fun up(id: Int) {
        if (!isDown(id)) return
        val snapshot = points.values.toList()
        points.remove(id)
        onFrame(TouchFrame(TouchAction.UP, id, snapshot))
    }

    fun releaseAll() = points.keys.toList().forEach(::up)
}

/** Hands out the lowest free finger id, so a control keeps its id while it is held. */
class PointerPool(private val size: Int = MAX_FINGERS) {
    private val used = BooleanArray(size)

    fun acquire(): Int? {
        val free = used.indexOfFirst { !it }
        if (free < 0) return null
        used[free] = true
        return free
    }

    fun release(id: Int) {
        if (id in 0 until size) used[id] = false
    }

    companion object {
        const val MAX_FINGERS = 10
    }
}

class EngineEnv(
    val surface: TouchSurface,
    val pool: PointerPool,
    val window: () -> WindowSize,
    val isAimActive: () -> Boolean,
    val sensitivity: Float,
    val clock: () -> Long,
    /** A control started or stopped looking (free look): the engine reroutes the mouse and the aim state. */
    val onLookChanged: () -> Unit = {},
)

interface ControlHandler {
    val bindings: List<Binding>
    fun onBinding(binding: Binding, isDown: Boolean) {}
    fun onMouseMove(dx: Float, dy: Float) {}
    fun onTick(now: Long) {}

    /** True when this control takes the mouse wheel. */
    val takesWheel: Boolean get() = false

    /** The wheel turned: [vertical] and [horizontal] are the scroll axes of the event (positive is up and right). */
    fun onWheel(vertical: Float, horizontal: Float) {}

    /** The mouse started or stopped aiming: whatever depends on the mouse lets go. */
    fun onAimChanged() {}

    /** True while this control holds the mouse for itself (free look). */
    val isLooking: Boolean get() = false

    /** Some control started or stopped looking: the normal aim lets its finger go while another one looks. */
    fun onLookChanged(isOtherLooking: Boolean) {}

    /** True while this control still needs the tick: a key held for autofire, a gesture running, a finger down. */
    val isActive: Boolean get() = false

    fun releaseAll()
}

/** A finger that one control holds: takes an id on down and gives it back on up. */
class HeldFinger(private val env: EngineEnv) {
    var id: Int? = null
        private set

    val isDown: Boolean get() = id != null

    fun press(x: Float, y: Float): Boolean {
        if (isDown) return true
        val acquired = env.pool.acquire() ?: return false
        id = acquired
        env.surface.down(acquired, x, y)
        return true
    }

    fun moveTo(x: Float, y: Float) {
        val current = id ?: return
        env.surface.move(current, x, y)
    }

    fun lift() {
        val current = id ?: return
        env.surface.up(current)
        env.pool.release(current)
        id = null
    }
}

class TapHandler(private val control: TapControl, private val env: EngineEnv) : ControlHandler {
    private val finger = HeldFinger(env)
    private var isHeld = false
    private var lastEdgeAt = 0L
    override val bindings = listOfNotNull(control.binding)

    val isRepeating: Boolean get() = control.repeatMs > 0
    override val isActive: Boolean get() = isHeld && isRepeating

    override fun onBinding(binding: Binding, isDown: Boolean) {
        isHeld = isDown && !isBlockedByAim(binding)
        if (!isHeld) return finger.lift()
        lastEdgeAt = env.clock()
        finger.press(control.x, control.y)
    }

    /** Autofire: each half of the interval the finger changes sides, so a full down and up takes repeatMs. */
    override fun onTick(now: Long) {
        if (!isHeld || !isRepeating || now - lastEdgeAt < control.repeatMs / 2) return
        lastEdgeAt = now
        if (finger.isDown) finger.lift() else finger.press(control.x, control.y)
    }

    /** A mouse button only fires while the mouse is captured for aiming. */
    private fun isBlockedByAim(binding: Binding) = binding is Binding.Mouse && !env.isAimActive()

    override fun onAimChanged() {
        if (control.binding !is Binding.Mouse) return
        isHeld = false
        finger.lift()
    }

    override fun releaseAll() {
        isHeld = false
        finger.lift()
    }
}

class JoystickHandler(private val control: JoystickControl, private val env: EngineEnv) : ControlHandler {
    private val finger = HeldFinger(env)
    private val held = mutableSetOf<Binding>()
    override val bindings = listOfNotNull(control.up, control.left, control.down, control.right)

    override fun onBinding(binding: Binding, isDown: Boolean) {
        if (isDown) held.add(binding) else held.remove(binding)
        refresh()
    }

    private fun refresh() {
        val dx = axisOf(control.right, control.left)
        val dy = axisOf(control.down, control.up)
        if (dx == 0f && dy == 0f) return release()
        val window = env.window()
        if (window.isEmpty) return
        val length = hypot(dx, dy)
        val reach = control.radius * window.shortSide
        if (!finger.isDown) {
            if (!finger.press(control.x, control.y)) return
        }
        finger.moveTo(
            Geometry.clampUnit(control.x + dx / length * reach / window.width),
            Geometry.clampUnit(control.y + dy / length * reach / window.height),
        )
    }

    private fun axisOf(positive: Binding?, negative: Binding?): Float =
        (if (positive in held) 1f else 0f) - (if (negative in held) 1f else 0f)

    private fun release() {
        finger.moveTo(control.x, control.y)
        finger.lift()
    }

    override fun releaseAll() {
        held.clear()
        finger.lift()
    }
}

/** A finger the mouse drags inside a region: down in the middle, lifted when it leaves or the mouse stops. */
class LookFinger(
    private val env: EngineEnv,
    private val left: Float,
    private val top: Float,
    private val right: Float,
    private val bottom: Float,
    private val sensitivityX: Float,
    private val sensitivityY: Float,
) {
    private val finger = HeldFinger(env)
    private var x = 0f
    private var y = 0f
    private var lastMoveAt = 0L

    val isDown: Boolean get() = finger.isDown

    fun move(dx: Float, dy: Float) {
        val window = env.window()
        if (window.isEmpty) return
        if (!finger.isDown && !startAtCenter()) return
        x += dx * sensitivityX * env.sensitivity / window.width
        y += dy * sensitivityY * env.sensitivity / window.height
        lastMoveAt = env.clock()
        if (isOutsideRegion()) return finger.lift()
        finger.moveTo(x, y)
    }

    private fun startAtCenter(): Boolean {
        x = (left + right) / 2f
        y = (top + bottom) / 2f
        return finger.press(x, y)
    }

    private fun isOutsideRegion() = x < left || x > right || y < top || y > bottom

    fun onTick(now: Long) {
        if (finger.isDown && now - lastMoveAt > IDLE_MS) finger.lift()
    }

    fun lift() = finger.lift()

    companion object {
        const val IDLE_MS = 90L
    }
}

class AimHandler(private val control: AimControl, private val env: EngineEnv) : ControlHandler {
    private val look = LookFinger(
        env, control.left, control.top, control.right, control.bottom, control.sensitivity, control.sensitivityY,
    )
    override val bindings = emptyList<Binding>()
    override val isActive: Boolean get() = look.isDown

    override fun onMouseMove(dx: Float, dy: Float) = look.move(dx, dy)

    override fun onTick(now: Long) = look.onTick(now)

    override fun onAimChanged() = look.lift()

    override fun onLookChanged(isOtherLooking: Boolean) {
        if (isOtherLooking) look.lift()
    }

    override fun releaseAll() = look.lift()
}

/** Free look: the key held turns the mouse into its own camera finger. The engine switches aim on for it and back. */
class FreeLookHandler(private val control: FreeLookControl, private val env: EngineEnv) : ControlHandler {
    private val look = LookFinger(
        env, control.left, control.top, control.right, control.bottom, control.sensitivity, control.sensitivityY,
    )
    private var isHeld = false
    override val bindings = listOfNotNull(control.binding)
    override val isLooking: Boolean get() = isHeld
    override val isActive: Boolean get() = isHeld && look.isDown

    override fun onBinding(binding: Binding, isDown: Boolean) {
        if (isHeld == isDown) return
        isHeld = isDown
        if (!isDown) look.lift()
        env.onLookChanged()
    }

    override fun onMouseMove(dx: Float, dy: Float) = look.move(dx, dy)

    override fun onTick(now: Long) = look.onTick(now)

    /** The mouse was given back while the key was held (the aim key): the look ends. */
    override fun onAimChanged() {
        if (env.isAimActive() || !isHeld) return
        releaseAll()
    }

    override fun releaseAll() {
        look.lift()
        if (!isHeld) return
        isHeld = false
        env.onLookChanged()
    }
}

/** Turns keys, mouse buttons and mouse movement into the touch stream of one profile. */
class KeyMapEngine(
    private val profile: Profile,
    clock: () -> Long,
    onFrame: (TouchFrame) -> Unit,
    /** The layout in use changed (the layout key): the host shows which one. */
    private val onSchemeChanged: (Int) -> Unit = {},
) {
    private val surface = TouchSurface(onFrame)
    private var window = WindowSize(0f, 0f)
    private var aimActive = false
    private val env = EngineEnv(
        surface, PointerPool(), { window }, { aimActive }, profile.sensitivity, clock, ::onLookChanged,
    )
    private var controls: List<Control> = profile.controls
    private var handlers: List<ControlHandler> = buildHandlers()
    private var byBinding: Map<Binding, List<ControlHandler>> = buildRoutes()
    private val held = mutableSetOf<Binding>()
    private var isLookActive = false
    private var isAimForcedByLook = false

    val isAimActive: Boolean get() = aimActive
    val hasAim: Boolean get() = controls.any { it is AimControl }

    /** The layout in use now. */
    var schemeIndex: Int = profile.activeIndex
        private set

    /** Autofire and gestures need the fast tick while they run. */
    val needsFastTick: Boolean get() = controls.any { it.isTimed }

    /** True while some handler needs the tick. When it is false the host can stop its timer until the next input. */
    val isBusy: Boolean get() = handlers.any { it.isActive }

    /** True when a control takes the wheel: it then goes to that control instead of anywhere else. */
    val hasWheel: Boolean get() = handlers.any { it.takesWheel }

    private fun buildHandlers(): List<ControlHandler> = controls.map { it.createHandler(env) }

    private fun buildRoutes(): Map<Binding, List<ControlHandler>> =
        handlers.flatMap { handler -> handler.bindings.map { it to handler } }.groupBy({ it.first }, { it.second })

    fun setWindow(size: WindowSize) {
        window = size
    }

    private val hasSchemes: Boolean get() = profile.schemes.size > 1

    private fun isSchemeKey(keyCode: Int) = hasSchemes && keyCode != KeyCodes.NONE && keyCode == profile.schemeKey

    fun isConsumingKey(keyCode: Int): Boolean =
        keyCode == profile.aimToggleKey && hasAim || isSchemeKey(keyCode) || byBinding.containsKey(Binding.Key(keyCode))

    /** True when the key belongs to the mapping and must not reach the game. */
    fun onKey(keyCode: Int, isDown: Boolean): Boolean {
        if (isSchemeKey(keyCode)) return onSchemeKey(isDown)
        if (keyCode == profile.aimToggleKey && hasAim) return onAimKey(isDown)
        return dispatchBinding(Binding.Key(keyCode), isDown)
    }

    private fun onSchemeKey(isDown: Boolean): Boolean {
        val isRepeat = isDown && !held.add(SCHEME_KEY)
        if (!isDown) held.remove(SCHEME_KEY)
        if (isDown && !isRepeat) cycleScheme()
        return true
    }

    /** Lets go of everything the old layout held, then plays the next one. The aim stays as it was. */
    fun cycleScheme() = switchScheme((schemeIndex + 1) % profile.schemes.size)

    private fun switchScheme(index: Int) {
        if (index == schemeIndex) return
        handlers.forEach { it.releaseAll() }
        schemeIndex = index
        controls = profile.schemes[index].controls
        handlers = buildHandlers()
        byBinding = buildRoutes()
        isLookActive = false
        isAimForcedByLook = false
        onSchemeChanged(index)
    }

    private fun onAimKey(isDown: Boolean): Boolean {
        val isRepeat = isDown && !held.add(AIM_KEY)
        if (!isDown) held.remove(AIM_KEY)
        if (isDown && !isRepeat) {
            isAimForcedByLook = false
            setAimActive(!aimActive)
        }
        return true
    }

    /** True when the button belongs to the mapping. Only mapped while the mouse is aiming. */
    fun onMouseButton(button: Int, isDown: Boolean): Boolean {
        if (!aimActive) return false
        return dispatchBinding(Binding.Mouse(button), isDown)
    }

    private fun dispatchBinding(binding: Binding, isDown: Boolean): Boolean {
        val targets = byBinding[binding] ?: return false
        val isRepeat = isDown && !held.add(binding)
        if (!isDown) held.remove(binding)
        if (!isRepeat) targets.forEach { it.onBinding(binding, isDown) }
        return true
    }

    /** The wheel goes to the first control that takes it, and only to that one. */
    fun onWheel(vertical: Float, horizontal: Float) {
        handlers.firstOrNull { it.takesWheel }?.onWheel(vertical, horizontal)
    }

    /** While a free look is held the mouse goes to it alone. */
    fun onMouseMove(dx: Float, dy: Float) {
        if (!aimActive) return
        val targets = handlers.filter { it.isLooking }.ifEmpty { handlers }
        targets.forEach { it.onMouseMove(dx, dy) }
    }

    /**
     * The first free look held turns the aim on when it was off (and remembers to turn it off again); the
     * last one released puts the mouse back the way it was. The normal aim lets its finger go meanwhile.
     */
    private fun onLookChanged() {
        val isLooking = handlers.any { it.isLooking }
        if (isLooking == isLookActive) return
        isLookActive = isLooking
        if (isLooking && !aimActive) {
            isAimForcedByLook = true
            setAimActive(true)
        }
        handlers.forEach { it.onLookChanged(isLooking) }
        if (isLooking || !isAimForcedByLook) return
        isAimForcedByLook = false
        setAimActive(false)
    }

    /** The mouse as one finger (outside aim): x and y are fractions of the window. Ignored while aiming. */
    fun mouseTouchDown(x: Float, y: Float) {
        if (aimActive) return
        surface.down(MOUSE_TOUCH_ID, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
    }

    fun mouseTouchMove(x: Float, y: Float) = surface.move(MOUSE_TOUCH_ID, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))

    fun mouseTouchUp() = surface.up(MOUSE_TOUCH_ID)

    val isMouseTouching: Boolean get() = surface.isDown(MOUSE_TOUCH_ID)

    fun onTick(now: Long) = handlers.forEach { it.onTick(now) }

    fun setAimActive(active: Boolean) {
        if (aimActive == active) return
        aimActive = active
        if (active) mouseTouchUp()
        held.removeAll { it is Binding.Mouse }
        handlers.forEach { it.onAimChanged() }
    }

    fun releaseAll() {
        handlers.forEach { it.releaseAll() }
        mouseTouchUp()
        held.clear()
        aimActive = false
        isLookActive = false
        isAimForcedByLook = false
    }

    companion object {
        /** Beyond the ids of the pool, so the mouse finger never takes one of a mapped key. */
        const val MOUSE_TOUCH_ID = 20

        // Stands for the aim toggle key in the held set (key code 0 is never a real key).
        private val AIM_KEY = Binding.Key(KeyCodes.NONE)
        private val SCHEME_KEY = Binding.Key(-1)
    }
}
