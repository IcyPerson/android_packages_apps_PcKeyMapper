package org.lineageos.pckeymapper.core

/** Android key codes the core needs by name (the values of android.view.KeyEvent). */
object KeyCodes {
    const val DPAD_UP = 19
    const val DPAD_DOWN = 20
    const val DPAD_LEFT = 21
    const val DPAD_RIGHT = 22
    const val A = 29
    const val D = 32
    const val E = 33
    const val K = 39
    const val M = 41
    const val S = 47
    const val W = 51
    const val F1 = 131
    const val F2 = 132
    const val ALT_LEFT = 57
    const val NONE = 0
}

/** Meta state bits (android.view.KeyEvent.META_*_ON) that make up a hotkey chord. */
object MetaMasks {
    const val SHIFT = 0x1
    const val ALT = 0x2
    const val CTRL = 0x1000
    const val META = 0x10000
    const val CHORD = SHIFT or ALT or CTRL or META
}

/** Mouse buttons (android.view.MotionEvent.BUTTON_*). */
object MouseButtons {
    const val PRIMARY = 1
    const val SECONDARY = 2
    const val TERTIARY = 4
    const val BACK = 8
    const val FORWARD = 16
    val ALL = listOf(PRIMARY, SECONDARY, TERTIARY, BACK, FORWARD)
}

/** A key (with the modifiers held) that triggers an action of the app itself. */
data class Hotkey(val meta: Int, val keyCode: Int) {
    fun isMatching(pressedKeyCode: Int, pressedMeta: Int): Boolean =
        pressedKeyCode == keyCode && (pressedMeta and MetaMasks.CHORD) == meta

    fun encode(): String = "$meta+$keyCode"

    companion object {
        fun parse(text: String?): Hotkey? {
            val parts = text?.split("+") ?: return null
            if (parts.size != 2) return null
            val meta = parts[0].toIntOrNull() ?: return null
            val key = parts[1].toIntOrNull() ?: return null
            return Hotkey(meta, key)
        }
    }
}

/** What a control listens to: a keyboard key or a mouse button. */
sealed interface Binding {
    fun encode(): String

    data class Key(val keyCode: Int) : Binding {
        override fun encode() = "key:$keyCode"
    }

    data class Mouse(val button: Int) : Binding {
        override fun encode() = "mouse:$button"
    }

    companion object {
        private val PARSERS: Map<String, (Int) -> Binding> = mapOf(
            "key" to ::Key,
            "mouse" to ::Mouse,
        )

        fun parse(text: String?): Binding? {
            val parts = text?.split(":") ?: return null
            if (parts.size != 2) return null
            val value = parts[1].toIntOrNull() ?: return null
            return PARSERS[parts[0]]?.invoke(value)
        }
    }
}
