package org.lineageos.pckeymapper

import android.content.Context
import android.graphics.RectF
import org.lineageos.pckeymapper.core.AimControl
import org.lineageos.pckeymapper.core.Binding
import org.lineageos.pckeymapper.core.Control
import org.lineageos.pckeymapper.core.JoystickControl
import org.lineageos.pckeymapper.core.TapControl

/**
 * One piece of text of a control. [text] is what the editor draws; [cap] is the short key name drawn over
 * the game while it is played (null when there is nothing to show, like an aim region or a key not set).
 */
data class LabelAt(val text: String, val x: Float, val y: Float, val cap: String? = text)

/** Where the text of each kind of control goes inside its bounds. The editor and the play overlay share it. */
object ControlLabels {
    fun layout(control: Control, bounds: RectF, labels: BindingLabels, context: Context): List<LabelAt> =
        LAYOUTS.getValue(control.kind)(control, bounds, labels, context)

    fun keyAt(labels: BindingLabels, binding: Binding?, x: Float, y: Float) =
        LabelAt(labels.of(binding), x, y, binding?.let(labels::of))

    private val LAYOUTS: Map<String, (Control, RectF, BindingLabels, Context) -> List<LabelAt>> = mapOf(
        TapControl.KIND to { control, r, labels, ctx ->
            val tap = control as TapControl
            val repeat = if (tap.repeatMs > 0) " " + ctx.getString(R.string.editor_repeat_tag, tap.repeatMs) else ""
            val key = keyAt(labels, tap.binding, r.centerX(), r.centerY() + 8f)
            listOf(key.copy(text = key.text + repeat))
        },
        JoystickControl.KIND to { control, r, labels, _ ->
            val stick = control as JoystickControl
            val reach = r.width() / 2f * 0.62f
            listOf(
                keyAt(labels, stick.up, r.centerX(), r.centerY() - reach),
                keyAt(labels, stick.left, r.centerX() - reach, r.centerY() + 8f),
                keyAt(labels, stick.down, r.centerX(), r.centerY() + reach + 16f),
                keyAt(labels, stick.right, r.centerX() + reach, r.centerY() + 8f),
            )
        },
        AimControl.KIND to { control, r, _, ctx ->
            val aim = control as AimControl
            val label = ctx.getString(R.string.editor_aim_label, aim.sensitivity, aim.sensitivityY)
            listOf(LabelAt(label, r.centerX(), r.centerY(), cap = null))
        },
    )
}
