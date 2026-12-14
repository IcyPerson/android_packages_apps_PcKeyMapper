package org.lineageos.pckeymapper

import android.content.Context
import android.graphics.RectF
import org.lineageos.pckeymapper.core.AimControl
import org.lineageos.pckeymapper.core.Binding
import org.lineageos.pckeymapper.core.Control
import org.lineageos.pckeymapper.core.JoystickControl
import org.lineageos.pckeymapper.core.ScrollControl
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
        ScrollControl.KIND to { control, r, labels, ctx -> layoutScroll(control as ScrollControl, r, labels, ctx) },
    )

    /** The first key sits at the top (or left) end, the second at the other; reversed swaps them. */
    private fun layoutScroll(scroll: ScrollControl, r: RectF, labels: BindingLabels, ctx: Context): List<LabelAt> {
        val arrows = if (scroll.isHorizontal) "\u2190" to "\u2192" else "\u2191" to "\u2193"
        val (startKey, endKey) = if (scroll.isReversed) scroll.second to scroll.first else scroll.first to scroll.second
        val (startAt, endAt, wheelAt) = if (scroll.isHorizontal) {
            Triple(r.left - 30f to r.centerY() + 8f, r.right + 30f to r.centerY() + 8f, r.centerX() to r.top - 14f)
        } else {
            Triple(r.centerX() to r.top - 8f, r.centerX() to r.bottom + 22f, r.right + 40f to r.centerY() + 8f)
        }
        val wheel = ctx.getString(R.string.label_wheel)
        return listOfNotNull(
            arrowKeyAt(labels, arrows.first, startKey, startAt),
            arrowKeyAt(labels, arrows.second, endKey, endAt),
            LabelAt(wheel, wheelAt.first, wheelAt.second).takeIf { scroll.usesWheel },
        )
    }

    private fun arrowKeyAt(labels: BindingLabels, arrow: String, key: Binding.Key?, at: Pair<Float, Float>): LabelAt {
        val name = arrow + " " + labels.of(key)
        return LabelAt(name, at.first, at.second, name.takeIf { key != null })
    }
}
