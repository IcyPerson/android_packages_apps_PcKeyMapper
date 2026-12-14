package org.lineageos.pckeymapper.core

/**
 * One mapped control. Its place is a fraction of the game window, so it follows the window when it is
 * moved or resized. Each kind knows its own bounds, how to be moved and resized, which keys it takes
 * and how to be played (its handler), so nothing outside switches on the kind.
 */
sealed interface Control {
    val id: String
    val kind: String

    /** Names of the bindings the editor asks for, in order. */
    val slots: List<String>

    fun createHandler(env: EngineEnv): ControlHandler
    fun findBounds(window: WindowSize): PxRect
    fun moved(dx: Float, dy: Float): Control
    fun resizedTo(px: Float, py: Float, window: WindowSize): Control
    fun findBinding(slot: String): Binding?
    fun withBinding(slot: String, binding: Binding?): Control
}

data class TapControl(
    override val id: String,
    val x: Float,
    val y: Float,
    val radius: Float = DEFAULT_RADIUS,
    val binding: Binding? = null,
    /** While the key is held, the finger goes down and up at this interval. 0 is a single tap. */
    val repeatMs: Int = 0,
) : Control {
    override val kind = KIND
    override val slots = listOf(SLOT_KEY)

    override fun createHandler(env: EngineEnv): ControlHandler = TapHandler(this, env)

    override fun findBounds(window: WindowSize) = Geometry.buildCircle(x, y, radius, window)

    override fun moved(dx: Float, dy: Float) =
        copy(x = Geometry.clampUnit(x + dx), y = Geometry.clampUnit(y + dy))

    override fun resizedTo(px: Float, py: Float, window: WindowSize) =
        copy(radius = Geometry.findRadiusTo(x, y, px, py, window))

    override fun findBinding(slot: String) = binding

    override fun withBinding(slot: String, binding: Binding?) = copy(binding = binding)

    companion object {
        const val KIND = "tap"
        const val SLOT_KEY = "key"
        const val DEFAULT_RADIUS = 0.05f
        const val MAX_REPEAT_MS = 1000
        val REPEAT_STEPS_MS = listOf(0, 50, 100, 200)
    }
}

data class JoystickControl(
    override val id: String,
    val x: Float,
    val y: Float,
    val radius: Float = DEFAULT_RADIUS,
    val up: Binding.Key? = null,
    val left: Binding.Key? = null,
    val down: Binding.Key? = null,
    val right: Binding.Key? = null,
) : Control {
    override val kind = KIND
    override val slots = listOf(SLOT_UP, SLOT_LEFT, SLOT_DOWN, SLOT_RIGHT)

    override fun createHandler(env: EngineEnv): ControlHandler = JoystickHandler(this, env)

    override fun findBounds(window: WindowSize) = Geometry.buildCircle(x, y, radius, window)

    override fun moved(dx: Float, dy: Float) =
        copy(x = Geometry.clampUnit(x + dx), y = Geometry.clampUnit(y + dy))

    override fun resizedTo(px: Float, py: Float, window: WindowSize) =
        copy(radius = Geometry.findRadiusTo(x, y, px, py, window))

    override fun findBinding(slot: String): Binding? = BINDINGS[slot]?.invoke(this)

    override fun withBinding(slot: String, binding: Binding?): Control {
        val key = binding as? Binding.Key
        val assign = ASSIGNERS[slot] ?: return this
        return assign(this, key)
    }

    companion object {
        const val KIND = "joystick"
        const val SLOT_UP = "up"
        const val SLOT_LEFT = "left"
        const val SLOT_DOWN = "down"
        const val SLOT_RIGHT = "right"
        const val DEFAULT_RADIUS = 0.12f

        private val BINDINGS: Map<String, (JoystickControl) -> Binding?> = mapOf(
            SLOT_UP to { c -> c.up },
            SLOT_LEFT to { c -> c.left },
            SLOT_DOWN to { c -> c.down },
            SLOT_RIGHT to { c -> c.right },
        )
        private val ASSIGNERS: Map<String, (JoystickControl, Binding.Key?) -> JoystickControl> = mapOf(
            SLOT_UP to { c, k -> c.copy(up = k) },
            SLOT_LEFT to { c, k -> c.copy(left = k) },
            SLOT_DOWN to { c, k -> c.copy(down = k) },
            SLOT_RIGHT to { c, k -> c.copy(right = k) },
        )
    }
}

/** The camera: mouse movement drags a finger inside this region. */
data class AimControl(
    override val id: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val sensitivity: Float = 1f,
    val sensitivityY: Float = sensitivity,
) : Control {
    override val kind = KIND
    override val slots = emptyList<String>()

    override fun createHandler(env: EngineEnv): ControlHandler = AimHandler(this, env)

    override fun findBounds(window: WindowSize) =
        PxRect(left * window.width, top * window.height, right * window.width, bottom * window.height)

    override fun moved(dx: Float, dy: Float): Control {
        val shiftX = Geometry.clampRange(dx, -left, 1f - right)
        val shiftY = Geometry.clampRange(dy, -top, 1f - bottom)
        return copy(left = left + shiftX, right = right + shiftX, top = top + shiftY, bottom = bottom + shiftY)
    }

    override fun resizedTo(px: Float, py: Float, window: WindowSize) = copy(
        right = Geometry.clampRange(px / window.width, left + MIN_SIDE, 1f),
        bottom = Geometry.clampRange(py / window.height, top + MIN_SIDE, 1f),
    )

    override fun findBinding(slot: String): Binding? = null

    override fun withBinding(slot: String, binding: Binding?): Control = this

    companion object {
        const val KIND = "aim"
        const val MIN_SIDE = 0.1f
        const val MIN_SENSITIVITY = 0.1f
        const val MAX_SENSITIVITY = 5f
    }
}
