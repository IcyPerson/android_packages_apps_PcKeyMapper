package org.lineageos.pckeymapper.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

data class MouseLookTuning(
    val accelerationEnabled: Boolean = true,
    val threshold: Float = 1.2f,
    val maxGain: Float = 2.5f,
    val exponent: Float = 1.35f,
    val smoothing: Float = 0.0f,
    val deadzone: Float = 0.0f,
)

class MouseLookProcessor(
    private val config: MouseLookTuning = MouseLookTuning(),
) {
    private var lastMotionMicros: Long? = null

    private var filteredX = 0f
    private var filteredY = 0f

    init {
        require(config.threshold.isFinite() && config.threshold > 0f)
        require(config.maxGain.isFinite() && config.maxGain >= 1f)
        require(config.exponent.isFinite() && config.exponent > 0f)
        require(config.smoothing in 0f..0.95f)
        require(config.deadzone.isFinite() && config.deadzone >= 0f)
    }

    private fun accelerationGain(
        dx: Float,
        dy: Float,
        elapsedMs: Float,
    ): Float {
        if (!config.accelerationEnabled) return 1f

        val speed = hypot(dx, dy) / elapsedMs.coerceAtLeast(0.25f)

        val ramp = (
            (speed - config.threshold) /
                (config.threshold * 3f)
            ).coerceIn(0f, 1f)

        return 1f + (config.maxGain - 1f) *
            ramp.pow(config.exponent)
    }

    fun process(
        rawDx: Float,
        rawDy: Float,
        timestampMicros: Long,
    ): Pair<Float, Float> {
        if (!rawDx.isFinite() || !rawDy.isFinite()) {
            return 0f to 0f
        }

        // Match WayTouch: zero-motion frames do not update the filter.
        if (rawDx == 0f && rawDy == 0f) {
            return 0f to 0f
        }

        val now = timestampMicros.coerceAtLeast(0L)

        val elapsedMs = lastMotionMicros?.let { previous ->
            (now - previous)
                .coerceAtLeast(0L)
                .toFloat()
                .div(1000f)
                .coerceAtLeast(0.25f)
        } ?: 8f

        lastMotionMicros = now

        val gain = accelerationGain(
            rawDx,
            rawDy,
            elapsedMs,
        )

        // Deadzone is applied to raw hardware counts.
        val dx = if (abs(rawDx) < config.deadzone) {
            0f
        } else {
            rawDx * gain
        }

        val dy = if (abs(rawDy) < config.deadzone) {
            0f
        } else {
            rawDy * gain
        }

        // WayTouch's EMA smoothing.
        val smoothing = config.smoothing
        val weight = 1f - smoothing

        filteredX = filteredX * smoothing + dx * weight
        filteredY = filteredY * smoothing + dy * weight

        return filteredX to filteredY
    }

    fun reset() {
        lastMotionMicros = null
        filteredX = 0f
        filteredY = 0f
    }
}