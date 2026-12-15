package org.lineageos.pckeymapper.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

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

    /** True when [isLooking] needs the mouse captured. A look held from a gamepad does not. */
    val needsMouseForLook: Boolean get() = true

    /** The analog axes this control reads. */
    val axes: List<Int> get() = emptyList()

    /** True while this control follows the mouse pointer (a skill cast held). */
    val wantsPointer: Boolean get() = false

    /** The pointer is at ([x], [y]), as fractions of the window (outside 0..1 when it is off the window). */
    fun onPointer(x: Float, y: Float) {}

    /** An analog axis moved: [value] is -1 to 1 (0 to 1 for a trigger). */
    fun onAxis(axis: Int, value: Float) {}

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

/** The two axes of an analog stick, with a dead zone: the deflection is 0 inside it and grows to 1 at the edge. */
class StickInput(private val stick: Binding.Stick?) {
    private var rawX = 0f
    private var rawY = 0f

    val axes: List<Int> = listOfNotNull(stick?.x, stick?.y)

    fun set(axis: Int, value: Float) {
        if (axis == stick?.x) rawX = value
        if (axis == stick?.y) rawY = value
    }

    val isDeflected: Boolean get() = hypot(rawX, rawY) > DEAD_ZONE

    /** How far the stick is pushed, 0 to 1, with the dead zone taken out. */
    val magnitude: Float
        get() {
            val length = min(hypot(rawX, rawY), 1f)
            return if (length <= DEAD_ZONE) 0f else (length - DEAD_ZONE) / (1f - DEAD_ZONE)
        }

    /** The direction the stick points, as a unit vector (0, 0 when it is not pushed). */
    val direction: Pair<Float, Float>
        get() {
            val length = hypot(rawX, rawY)
            return if (length <= DEAD_ZONE) 0f to 0f else rawX / length to rawY / length
        }

    fun reset() {
        rawX = 0f
        rawY = 0f
    }

    companion object {
        const val DEAD_ZONE = 0.15f
    }
}

/** A stick that turns a camera finger: the deflection is a speed, applied on each tick. */
class StickLook(private val env: EngineEnv, stick: Binding.Stick?) {
    private val input = StickInput(stick)
    private var lastAt = 0L

    val axes: List<Int> get() = input.axes
    val isDeflected: Boolean get() = input.isDeflected

    fun onAxis(axis: Int, value: Float) {
        val wasDeflected = input.isDeflected
        input.set(axis, value)
        if (!wasDeflected && input.isDeflected) lastAt = env.clock()
    }

    fun drive(now: Long, look: LookFinger) {
        if (!input.isDeflected) return
        val seconds = (now - lastAt).coerceIn(0L, MAX_STEP_MS) / 1000f
        lastAt = now
        val (dx, dy) = input.direction
        val speed = input.magnitude * SPEED_PX_PER_S * seconds
        look.move(dx * speed, dy * speed)
    }

    fun reset() = input.reset()

    companion object {
        /** Pixels of mouse movement a fully pushed stick stands for, per second. */
        const val SPEED_PX_PER_S = 1400f
        const val MAX_STEP_MS = 50L
    }
}

class JoystickHandler(private val control: JoystickControl, private val env: EngineEnv) : ControlHandler {
    private val finger = HeldFinger(env)
    private val held = mutableSetOf<Binding>()
    private val stick = StickInput(control.stick)
    override val bindings = listOfNotNull(control.up, control.left, control.down, control.right)
    override val axes: List<Int> get() = stick.axes

    override fun onBinding(binding: Binding, isDown: Boolean) {
        if (isDown) held.add(binding) else held.remove(binding)
        refresh()
    }

    override fun onAxis(axis: Int, value: Float) {
        stick.set(axis, value)
        refresh()
    }

    /** The analog stick wins while it is pushed (the distance follows the deflection); the keys always reach the edge. */
    private fun refresh() {
        val (dx, dy) = if (stick.isDeflected) stick.direction else keyDirection()
        if (dx == 0f && dy == 0f) return release()
        val window = env.window()
        if (window.isEmpty) return
        val length = hypot(dx, dy)
        val reach = control.radius * window.shortSide * (if (stick.isDeflected) stick.magnitude else 1f)
        if (!finger.isDown) {
            if (!finger.press(control.x, control.y)) return
        }
        finger.moveTo(
            Geometry.clampUnit(control.x + dx / length * reach / window.width),
            Geometry.clampUnit(control.y + dy / length * reach / window.height),
        )
    }

    private fun keyDirection() = axisOf(control.right, control.left) to axisOf(control.down, control.up)

    private fun axisOf(positive: Binding?, negative: Binding?): Float =
        (if (positive in held) 1f else 0f) - (if (negative in held) 1f else 0f)

    private fun release() {
        finger.moveTo(control.x, control.y)
        finger.lift()
    }

    override fun releaseAll() {
        held.clear()
        stick.reset()
        finger.lift()
    }
}

/** A skill cast: the key puts a finger on the skill button, the pointer drags it, letting go lifts (casts). */
class SkillHandler(private val control: SkillControl, private val env: EngineEnv) : ControlHandler {
    private val finger = HeldFinger(env)
    private var isHeld = false
    override val bindings = listOfNotNull(control.binding, control.cancelKey)
    override val wantsPointer: Boolean get() = isHeld

    override fun onBinding(binding: Binding, isDown: Boolean) {
        if (binding == control.binding) return if (isDown) start() else end()
        if (isDown) cancel()
    }

    private fun start() {
        if (isHeld || !finger.press(control.x, control.y)) return
        isHeld = true
    }

    private fun end() {
        isHeld = false
        finger.lift()
    }

    /** The cancel key: the finger goes to the cancel button (or back to the skill button) and lifts there. */
    private fun cancel() {
        if (!isHeld) return
        val (x, y) = findCancelPoint() ?: (control.x to control.y)
        finger.moveTo(x, y)
        end()
    }

    override fun onPointer(x: Float, y: Float) {
        if (!isHeld) return
        val window = env.window()
        if (window.isEmpty) return
        val (targetX, targetY) = findTarget(x, y, window)
        finger.moveTo(targetX, targetY)
    }

    private fun findCancelPoint(): Pair<Float, Float>? {
        val x = control.cancelX ?: return null
        val y = control.cancelY ?: return null
        return x to y
    }

    private fun findTarget(x: Float, y: Float, window: WindowSize): Pair<Float, Float> {
        val cancel = findCancelPoint()
        val zone = SkillControl.CANCEL_ZONE * window.shortSide
        val isInZone = cancel != null &&
            hypot((x - cancel.first) * window.width, (y - cancel.second) * window.height) <= zone
        if (isInZone) return cancel!!
        val dx = (x - control.centerX) * window.width
        val dy = (y - control.centerY) * window.height
        val distance = hypot(dx, dy)
        if (distance == 0f) return control.x to control.y
        val reach = control.reach * window.shortSide * min(distance / (control.range * window.shortSide), 1f)
        return Geometry.clampUnit(control.x + dx / distance * reach / window.width) to
            Geometry.clampUnit(control.y + dy / distance * reach / window.height)
    }

    override fun releaseAll() = end()
}

/**
 * A finger the mouse drags inside a region. It goes down in the middle on the first move and every mouse event moves it
 * at once, with no rounding (the place is a fraction kept as a float). It stays down while the mouse rests near the
 * middle, so a small move after a pause goes on with the same drag: a new touch would first have to cross the game's
 * touch slop, and that is what makes small moves feel stuck. It lifts and starts again in the middle when it reaches
 * the edge, carrying the step that took it there, and when the mouse rests with the finger far from the middle.
 */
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
    private val centerX = (left + right) / 2f
    private val centerY = (top + bottom) / 2f
    private var x = 0f
    private var y = 0f
    private var lastMoveAt = 0L

    val isDown: Boolean get() = finger.isDown

    /** The finger rests far from the middle: the tick lifts it after IDLE_MS, so the next move has room again. */
    val isWaitingToRecenter: Boolean get() = finger.isDown && isFarFromCenter()

    fun move(dx: Float, dy: Float) {
        val window = env.window()
        if (window.isEmpty) return
        val stepX = dx * sensitivityX * env.sensitivity / window.width
        val stepY = dy * sensitivityY * env.sensitivity / window.height
        lastMoveAt = env.clock()
        if (!finger.isDown) return pressAtCenter(stepX, stepY, window)
        x += stepX
        y += stepY
        if (!isOutsideRegion()) return finger.moveTo(x, y)
        finger.lift()
        pressAtCenter(stepX, stepY, window)
    }

    /**
     * A new touch for a step: it goes down a touch slop behind the middle (against the step) and the step's move
     * crosses the slop right away, so the game turns the camera on the first move instead of eating it.
     */
    private fun pressAtCenter(stepX: Float, stepY: Float, window: WindowSize) {
        val (backX, backY) = findSlopBehind(stepX, stepY, window)
        if (!finger.press(clampX(centerX - backX), clampY(centerY - backY))) return
        x = clampX(centerX + stepX)
        y = clampY(centerY + stepY)
        finger.moveTo(x, y)
    }

    /** The touch slop as a step of the same direction as ([stepX], [stepY]), in fractions of the window. */
    private fun findSlopBehind(stepX: Float, stepY: Float, window: WindowSize): Pair<Float, Float> {
        val length = hypot(stepX * window.width, stepY * window.height)
        if (length == 0f) return 0f to 0f
        val scale = TOUCH_SLOP_PX / length
        return stepX * scale to stepY * scale
    }

    private fun clampX(value: Float) = Geometry.clampRange(value, left, right)

    private fun clampY(value: Float) = Geometry.clampRange(value, top, bottom)

    private fun isOutsideRegion() = x < left || x > right || y < top || y > bottom

    private fun isFarFromCenter() =
        abs(x - centerX) > (right - left) / 2f * RECENTER_AT || abs(y - centerY) > (bottom - top) / 2f * RECENTER_AT

    fun onTick(now: Long) {
        if (isWaitingToRecenter && now - lastMoveAt > IDLE_MS) finger.lift()
    }

    fun lift() = finger.lift()

    companion object {
        const val IDLE_MS = 90L

        /** How far from the middle (as a part of the way to the edge) the finger may rest before the tick lifts it. */
        const val RECENTER_AT = 0.5f

        /** A little more than the usual touch slop (8 dp at 160 dpi, Unity's 10 px drag threshold). */
        const val TOUCH_SLOP_PX = 12f
    }
}

class AimHandler(private val control: AimControl, private val env: EngineEnv) : ControlHandler {
    private val look = LookFinger(
        env, control.left, control.top, control.right, control.bottom, control.sensitivity, control.sensitivityY,
    )
    private val pad = StickLook(env, control.stick)
    private var isOtherLooking = false
    override val bindings = emptyList<Binding>()
    override val axes: List<Int> get() = pad.axes
    override val isActive: Boolean get() = look.isWaitingToRecenter || pad.isDeflected

    override fun onMouseMove(dx: Float, dy: Float) = look.move(dx, dy)

    override fun onAxis(axis: Int, value: Float) = pad.onAxis(axis, value)

    override fun onTick(now: Long) {
        if (!isOtherLooking) pad.drive(now, look)
        look.onTick(now)
    }

    override fun onAimChanged() = look.lift()

    override fun onLookChanged(isOtherLooking: Boolean) {
        this.isOtherLooking = isOtherLooking
        if (isOtherLooking) look.lift()
    }

    override fun releaseAll() {
        pad.reset()
        look.lift()
    }
}

/** Free look: the key held turns the mouse into its own camera finger. The engine switches aim on for it and back. */
class FreeLookHandler(private val control: FreeLookControl, private val env: EngineEnv) : ControlHandler {
    private val look = LookFinger(
        env, control.left, control.top, control.right, control.bottom, control.sensitivity, control.sensitivityY,
    )
    private val pad = StickLook(env, control.stick)
    private var isHeld = false
    override val bindings = listOfNotNull(control.binding)
    override val isLooking: Boolean get() = isHeld
    override val needsMouseForLook: Boolean get() = control.binding is Binding.Key
    override val axes: List<Int> get() = pad.axes
    override val isActive: Boolean get() = isHeld && (look.isWaitingToRecenter || pad.isDeflected)

    override fun onBinding(binding: Binding, isDown: Boolean) {
        if (isHeld == isDown) return
        isHeld = isDown
        if (!isDown) look.lift()
        env.onLookChanged()
    }

    override fun onMouseMove(dx: Float, dy: Float) = look.move(dx, dy)

    override fun onAxis(axis: Int, value: Float) = pad.onAxis(axis, value)

    override fun onTick(now: Long) {
        if (isHeld) pad.drive(now, look)
        look.onTick(now)
    }

    /** The mouse was given back while the key was held (the aim key): the look ends. */
    override fun onAimChanged() {
        if (env.isAimActive() || !isHeld || !needsMouseForLook) return
        releaseAll()
    }

    override fun releaseAll() {
        pad.reset()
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

    /** True while a control follows the pointer, so the host has to forward the mouse position. */
    val wantsPointer: Boolean get() = handlers.any { it.wantsPointer }

    /** The pointer moved to ([x], [y]) in fractions of the window. */
    fun onPointer(x: Float, y: Float) = handlers.forEach { it.onPointer(x, y) }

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
        isAimKey(keyCode) || isSchemeKey(keyCode) || byBinding.containsKey(Binding.Key(keyCode))

    /**
     * The aim key works while the layout has an aim, and also while the aim is on in a layout without one (the
     * layout key was pressed while aiming), so the mouse can always be given back. Its release follows its press.
     */
    private fun isAimKey(keyCode: Int) = keyCode == profile.aimToggleKey && (hasAim || aimActive || AIM_KEY in held)

    /** True when the key belongs to the mapping and must not reach the game. */
    fun onKey(keyCode: Int, isDown: Boolean): Boolean {
        if (isSchemeKey(keyCode)) return onSchemeKey(isDown)
        if (isAimKey(keyCode)) return onAimKey(isDown)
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

    /** A gamepad button went down or up. True when the mapping takes it. */
    fun onPadButton(keyCode: Int, isDown: Boolean): Boolean = dispatchBinding(Binding.Pad(keyCode), isDown)

    /** True when some control of the layout reads a gamepad axis, so the host has to forward them. */
    val usesPadAxes: Boolean get() = handlers.any { it.axes.isNotEmpty() } || byBinding.keys.any { it is Binding.Axis }

    /**
     * A gamepad axis moved. Analog controls read the value; a binding on one direction of the axis is down while
     * the axis is pushed past ON_AT and up again below OFF_AT, so a worn stick or a trigger does not flutter.
     */
    fun onPadAxis(axis: Int, value: Float) {
        handlers.filter { axis in it.axes }.forEach { it.onAxis(axis, value) }
        AXIS_SIGNS.forEach { sign -> updateAxisButton(Binding.Axis(axis, sign), value * sign) }
    }

    private fun updateAxisButton(binding: Binding.Axis, pushed: Float) {
        if (!byBinding.containsKey(binding)) return
        val isDown = binding in held
        if (!isDown && pushed >= AXIS_ON_AT) dispatchBinding(binding, true)
        if (isDown && pushed <= AXIS_OFF_AT) dispatchBinding(binding, false)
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
        if (isLooking && !aimActive && handlers.any { it.isLooking && it.needsMouseForLook }) {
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
        const val AXIS_ON_AT = 0.6f
        const val AXIS_OFF_AT = 0.4f
        private val AXIS_SIGNS = listOf(-1, 1)
        private val AIM_KEY = Binding.Key(KeyCodes.NONE)
        private val SCHEME_KEY = Binding.Key(-1)
    }
}
