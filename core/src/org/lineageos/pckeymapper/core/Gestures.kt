package org.lineageos.pckeymapper.core

/** One finger that glides from a point to another in a set time. The tick moves it; it lifts at the end. */
class Glide(env: EngineEnv, private val clock: () -> Long) {
    private val finger = HeldFinger(env)
    private var fromX = 0f
    private var fromY = 0f
    private var toX = 0f
    private var toY = 0f
    private var startedAt = 0L
    private var durationMs = 1L

    val isRunning: Boolean get() = finger.isDown

    /** False when there is no free finger. Points are fractions of the window. */
    fun start(fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long): Boolean {
        this.fromX = fromX
        this.fromY = fromY
        this.toX = toX
        this.toY = toY
        this.durationMs = durationMs.coerceAtLeast(1L)
        startedAt = clock()
        return finger.press(fromX, fromY)
    }

    fun onTick(now: Long) {
        if (!isRunning) return
        val done = ((now - startedAt).toFloat() / durationMs).coerceIn(0f, 1f)
        finger.moveTo(fromX + (toX - fromX) * done, fromY + (toY - fromY) * done)
        if (done >= 1f) finger.lift()
    }

    fun cancel() = finger.lift()
}

/** Gestures wait in a line, so a fast wheel loses no notch: the next starts when the one running ends. */
class GestureQueue<T>(private val limit: Int = MAX_WAITING) {
    private val waiting = ArrayDeque<T>()

    fun add(item: T) {
        if (waiting.size < limit) waiting.addLast(item)
    }

    fun poll(): T? = waiting.removeFirstOrNull()

    fun clear() = waiting.clear()

    companion object {
        const val MAX_WAITING = 4
    }
}

class ScrollHandler(private val control: ScrollControl, private val env: EngineEnv) : ControlHandler {
    private val glide = Glide(env, env.clock)
    private val queue = GestureQueue<Int>()
    private var heldSign = 0
    override val bindings = listOfNotNull(control.first, control.second)
    override val takesWheel: Boolean get() = control.usesWheel

    /** +1 moves the finger down (or right): the content goes up (or left). */
    private fun signOf(binding: Binding): Int = (if (binding == control.first) 1 else -1) * reversal()

    private fun reversal() = if (control.isReversed) -1 else 1

    override fun onBinding(binding: Binding, isDown: Boolean) {
        val sign = signOf(binding)
        if (!isDown) {
            if (heldSign == sign) heldSign = 0
            return
        }
        heldSign = sign
        queue.add(sign)
        advance()
    }

    /** Wheel up is content up, so the finger goes down. A wheel to the right is the opposite on x. */
    override fun onWheel(vertical: Float, horizontal: Float) {
        val sign = if (control.isHorizontal) -Math.signum(horizontal) else Math.signum(vertical)
        if (sign == 0f) return
        queue.add(sign.toInt() * reversal())
        advance()
    }

    override fun onTick(now: Long) {
        glide.onTick(now)
        advance()
    }

    private fun advance() {
        if (glide.isRunning) return
        val sign = queue.poll() ?: heldSign.takeIf { it != 0 } ?: return
        val window = env.window()
        if (window.isEmpty) return
        val half = control.step * window.shortSide / 2f
        val reachX = if (control.isHorizontal) sign * half / window.width else 0f
        val reachY = if (control.isHorizontal) 0f else sign * half / window.height
        glide.start(
            Geometry.clampUnit(control.x - reachX), Geometry.clampUnit(control.y - reachY),
            Geometry.clampUnit(control.x + reachX), Geometry.clampUnit(control.y + reachY),
            GLIDE_MS,
        )
    }

    override fun releaseAll() {
        heldSign = 0
        queue.clear()
        glide.cancel()
    }

    companion object {
        const val GLIDE_MS = 140L
    }
}

/** One press, one swipe from A to B. Letting go early does not cut it short; pressing again while it runs does nothing. */
class SwipeHandler(private val control: SwipeControl, private val env: EngineEnv) : ControlHandler {
    private val glide = Glide(env, env.clock)
    override val bindings = listOfNotNull(control.binding)

    override fun onBinding(binding: Binding, isDown: Boolean) {
        if (!isDown || glide.isRunning) return
        glide.start(control.x, control.y, control.toX, control.toY, control.durationMs.toLong())
    }

    override fun onTick(now: Long) = glide.onTick(now)

    override fun releaseAll() = glide.cancel()
}
