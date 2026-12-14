package org.lineageos.pckeymapper.core

/** The mapping of one game (one package). */
data class Profile(
    val packageName: String,
    val label: String,
    val isEnabled: Boolean = true,
    val sensitivity: Float = 1f,
    val aimToggleKey: Int = KeyCodes.F1,
    /** The game is told there is no physical keyboard or mouse while the mapping runs. */
    val isInputHidden: Boolean = false,
    val controls: List<Control> = emptyList(),
) {
    fun withControl(control: Control): Profile =
        copy(controls = controls.filter { it.id != control.id } + control)

    fun withoutControl(id: String): Profile = copy(controls = controls.filter { it.id != id })

    fun replacedControl(control: Control): Profile =
        copy(controls = controls.map { if (it.id == control.id) control else it })

    fun findControl(id: String): Control? = controls.firstOrNull { it.id == id }

    companion object {
        const val MIN_SENSITIVITY = 0.1f
        const val MAX_SENSITIVITY = 5f
    }
}

/** App wide settings, shared by every profile. */
data class KeymapperSettings(
    val editorHotkey: Hotkey = Hotkey(MetaMasks.CTRL or MetaMasks.SHIFT, KeyCodes.K),
    val pauseHotkey: Hotkey = Hotkey(MetaMasks.CTRL or MetaMasks.SHIFT, KeyCodes.M),
    val isHintShown: Boolean = true,
    /** How strong the key labels over the game are, in percent. 0 turns them off. */
    val labelOpacity: Int = KeymapperSettings.DEFAULT_LABEL_OPACITY,
) {
    companion object {
        const val DEFAULT_LABEL_OPACITY = 70
        const val MAX_LABEL_OPACITY = 100
    }
}

object ControlIds {
    /** An id not used yet in the profile, like tap-3. */
    fun buildNext(profile: Profile, kind: String): String {
        val taken = profile.controls.map { it.id }.toSet()
        return generateSequence(1) { it + 1 }.map { "$kind-$it" }.first { it !in taken }
    }
}

object ControlFactory {
    private val BUILDERS: Map<String, (String) -> Control> = mapOf(
        TapControl.KIND to { id -> TapControl(id, 0.5f, 0.5f) },
        JoystickControl.KIND to { id ->
            JoystickControl(
                id, 0.18f, 0.72f,
                up = Binding.Key(KeyCodes.W), left = Binding.Key(KeyCodes.A),
                down = Binding.Key(KeyCodes.S), right = Binding.Key(KeyCodes.D),
            )
        },
        AimControl.KIND to { id -> AimControl(id, 0.5f, 0.1f, 0.95f, 0.9f) },
        ScrollControl.KIND to { id -> ScrollControl(id, 0.5f, 0.5f) },
        SwipeControl.KIND to { id -> SwipeControl(id, 0.5f, 0.6f, 0.5f, 0.3f) },
        PinchControl.KIND to { id -> PinchControl(id, 0.5f, 0.5f) },
        FreeLookControl.KIND to { id -> FreeLookControl(id, 0.5f, 0.1f, 0.95f, 0.9f, binding = Binding.Key(KeyCodes.ALT_LEFT)) },
    )

    val KINDS: List<String> = BUILDERS.keys.toList()

    fun build(profile: Profile, kind: String): Control? =
        BUILDERS[kind]?.invoke(ControlIds.buildNext(profile, kind))
}
