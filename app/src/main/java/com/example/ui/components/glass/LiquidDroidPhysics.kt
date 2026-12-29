package com.example.ui.components.glass

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.expm1
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Exact Kotlin port of LiquidDroid's `library/glass/src/dynamics.rs` and
 * `library/glass/src/navigation/accessory.rs` minimization state machine.
 */
internal class LiquidSpring(initial: Float = 0f) {
    private var x: Double = if (initial.isFinite()) initial.toDouble() else 0.0
    private var velocity: Double = 0.0
    var target: Double = x
        private set

    val position: Float get() = x.toFloat()
    val speed: Float get() = velocity.toFloat()
    val active: Boolean get() = x != target || velocity != 0.0

    fun retarget(next: Float) {
        if (next.isFinite()) {
            target = next.toDouble()
        }
    }

    fun finish() {
        x = target
        velocity = 0.0
    }

    /** Exact underdamped harmonic oscillator solution with fixed damping ratio 0.8. */
    fun step(seconds: Double, response: Double) {
        integrate(seconds, response, damping = 0.8, tolerance = 0.0001)
    }

    fun integrate(seconds: Double, response: Double, damping: Double, tolerance: Double) {
        if (!active || !(seconds > 0.0 && seconds.isFinite())) return
        if (!response.isFinite() || response <= 0.0 || seconds > 2.0) {
            finish()
            return
        }
        val omega = (2.0 * PI) / response.coerceIn(0.04, 2.0)
        val decay = damping * omega
        val frequency = sqrt(max(0.0, 1.0 - damping * damping)) * omega
        val scaled: Double
        val cosTerm: Double
        if (frequency == 0.0) {
            scaled = seconds
            cosTerm = 1.0
        } else {
            val angle = frequency * seconds
            scaled = sin(angle) / frequency
            cosTerm = cos(angle)
        }
        val envelope = exp(-decay * seconds)
        val delta = x - target
        x = target + envelope * (delta * cosTerm + (velocity + decay * delta) * scaled)
        velocity = envelope * (velocity * cosTerm - (decay * velocity + omega * omega * delta) * scaled)
        if (abs(x - target) < tolerance && abs(velocity) < 10.0 * tolerance) {
            finish()
        }
    }
}

internal data class LiquidLensPose(
    val center: Float,
    val sample: Float,
    val scaleX: Float,
    val scaleY: Float,
    val lift: Float,
)

/**
 * Port of LiquidDroid's `Lens` with `LensProfile::Tab`.
 * - Center spring: damping 0.85, response 0.20s while held/dragging, 0.40s on release.
 * - Leading sample: exponential filter with 19ms time constant (blended 10% into pose).
 * - Lift spring: response 0.25s, damping 1.0, 220ms minimum lifetime on quick taps,
 *   8.33ms initial lead step so frame 1 already shows lift displacement.
 * - Area-preserving squash & stretch: stretch = 1 + 0.15 * tanh(|speed| / 1100).
 */
internal class LiquidTabLens(initial: Float = 0f) {
    private val center = LiquidSpring(initial)
    private val lift = LiquidSpring(0f)
    private var sample: Double = initial.toDouble()
    private var held: Boolean = false
    private var remaining: Double = 0.0

    fun target(x: Float, isHeld: Boolean) {
        val resting = !lift.active && lift.position == 0f
        center.retarget(x)
        if (isHeld) {
            lift.retarget(1f)
        }
        if (isHeld && !held) {
            remaining = MIN_LIFT_LIFETIME_SEC
            if (resting) {
                lift.integrate(INITIAL_LEAD_SEC, LIFT_RESPONSE_SEC, LIFT_DAMPING, LIFT_TOLERANCE)
            }
        }
        held = isHeld
        if (!isHeld && remaining <= 0.0 && !waitingForCenter()) {
            lift.retarget(0f)
        }
    }

    private fun waitingForCenter(): Boolean =
        abs(center.target - center.position) > 8.0 && lift.target > 0.0

    val active: Boolean
        get() = center.active || lift.active || sample != center.target || remaining > 0.0

    fun advance(dt: Double, reduced: Boolean = false): LiquidLensPose {
        if (reduced || (dt.isFinite() && dt > 2.0)) {
            center.finish()
            remaining = 0.0
            lift.retarget(if (held) 1f else 0f)
            lift.finish()
            sample = center.target
        } else if (active && dt.isFinite() && dt > 0.0) {
            // Leading sample follows pointer faster than bezel (tau = 19ms).
            sample += (center.target - sample) * -expm1(-dt / LEADING_SAMPLE_TAU_SEC)
            if (abs(sample - center.target) < 0.0001) {
                sample = center.target
            }
            center.integrate(
                seconds = dt,
                response = if (held) CENTER_HELD_RESPONSE_SEC else CENTER_RELEASE_RESPONSE_SEC,
                damping = CENTER_DAMPING,
                tolerance = CENTER_TOLERANCE,
            )
            val rise = dt.coerceAtMost(remaining)
            remaining -= rise
            if (held || waitingForCenter()) {
                lift.integrate(dt, LIFT_RESPONSE_SEC, LIFT_DAMPING, LIFT_TOLERANCE)
            } else {
                lift.integrate(rise, LIFT_RESPONSE_SEC, LIFT_DAMPING, LIFT_TOLERANCE)
                if (remaining <= 0.0) {
                    lift.retarget(0f)
                    lift.integrate(dt - rise, LIFT_RESPONSE_SEC, LIFT_DAMPING, LIFT_TOLERANCE)
                }
            }
        }
        return pose(reduced)
    }

    fun pose(reduced: Boolean = false): LiquidLensPose {
        if (reduced) {
            val x = center.target.toFloat()
            return LiquidLensPose(center = x, sample = x, scaleX = 1f, scaleY = 1f, lift = 0f)
        }
        val clampedLift = lift.position.coerceIn(0f, 1.15f)
        val stretch = (1.0 + 0.15 * tanh(abs(center.speed.toDouble()) / 1100.0)).toFloat()
        return LiquidLensPose(
            center = center.position,
            sample = sample.toFloat(),
            scaleX = stretch,
            scaleY = 1f / stretch,
            lift = clampedLift,
        )
    }

    /** Exact LensProfile::Tab extent: expands +16dp width and +16dp height at full lift. */
    fun tabExtentDp(cellWidthDp: Float, baseHeightDp: Float, liftAmount: Float): Pair<Float, Float> =
        (cellWidthDp + 16f * liftAmount) to (baseHeightDp + 16f * liftAmount)

    companion object {
        const val CELL_UNITS = 88f
        private const val LEADING_SAMPLE_TAU_SEC = 0.019
        private const val CENTER_HELD_RESPONSE_SEC = 0.20
        private const val CENTER_RELEASE_RESPONSE_SEC = 0.40
        private const val CENTER_DAMPING = 0.85
        private const val CENTER_TOLERANCE = 0.05
        private const val LIFT_RESPONSE_SEC = 0.25
        private const val LIFT_DAMPING = 1.0
        private const val LIFT_TOLERANCE = 0.001
        private const val MIN_LIFT_LIFETIME_SEC = 0.22
        private const val INITIAL_LEAD_SEC = 1.0 / 120.0
    }
}

/**
 * Port of LiquidDroid's `Minimization` in `library/glass/src/navigation/accessory.rs`.
 * - Scroll down >= 36dp collapses the dock to the single leading circular button.
 * - Scroll up >= 20dp or near top (y <= 8dp) expands the dock back.
 * - Spring: response 0.34s, damping 0.8.
 */
@Stable
class LiquidDroidMinimizationState {
    private val spring = LiquidSpring(0f)
    private var anchorDp = 0f
    private var accumulatedDeltaDp = 0f

    var compact by mutableStateOf(false)
        private set

    var progress by mutableFloatStateOf(0f)
        private set

    val isAnimating: Boolean get() = spring.active

    fun onScrollDeltaDp(deltaDownDp: Float, keepExpanded: Boolean = false) {
        if (keepExpanded) {
            expand()
            return
        }
        if (!deltaDownDp.isFinite() || deltaDownDp == 0f) return
        // Maintain relative offset estimate across heterogeneous LazyLists & Grids.
        accumulatedDeltaDp = (accumulatedDeltaDp + deltaDownDp).coerceAtLeast(0f)
        if (accumulatedDeltaDp <= EXPAND_TOP_THRESHOLD_DP) {
            expand()
            return
        }
        if (compact) {
            anchorDp = max(anchorDp, accumulatedDeltaDp)
            if (anchorDp - accumulatedDeltaDp >= EXPAND_SCROLL_UP_DP) {
                expand()
            }
        } else {
            anchorDp = anchorDp.coerceAtMost(accumulatedDeltaDp)
            if (accumulatedDeltaDp - anchorDp >= COLLAPSE_SCROLL_DOWN_DP) {
                collapse()
            }
        }
    }

    fun collapse() {
        if (!compact) {
            compact = true
            spring.retarget(1f)
            anchorDp = accumulatedDeltaDp
        }
    }

    fun expand() {
        if (compact || spring.target != 0.0) {
            compact = false
            spring.retarget(0f)
            anchorDp = accumulatedDeltaDp
        }
    }

    fun resetScrollAnchor() {
        accumulatedDeltaDp = 0f
        anchorDp = 0f
        expand()
    }

    fun advance(dt: Double, reduced: Boolean = false): Boolean {
        if (!spring.active) return false
        if (reduced) {
            spring.finish()
        } else {
            spring.step(dt, MINIMIZATION_RESPONSE_SEC)
        }
        progress = spring.position.coerceIn(0f, 1f)
        return spring.active
    }

    companion object {
        const val COLLAPSE_SCROLL_DOWN_DP = 36f
        const val EXPAND_SCROLL_UP_DP = 20f
        const val EXPAND_TOP_THRESHOLD_DP = 8f
        private const val MINIMIZATION_RESPONSE_SEC = 0.34
    }
}
