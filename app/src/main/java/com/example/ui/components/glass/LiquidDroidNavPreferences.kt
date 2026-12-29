package com.example.ui.components.glass

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persisted configuration for the LiquidDroid glass navigation bar.
 * Matches LiquidDroid's GlassSettings defaults:
 * - diffusion: 0.5f (0f = Clear, 0.5f = Default, 1f = Tinted)
 * - refractionEnabled: true (AGSL optical rim refraction on API 33+)
 * - keepTabsExpanded: false (scroll down >= 36dp collapses to a single circular button)
 */
object LiquidDroidNavPreferences {
    private const val PREFS_NAME = "liquid_droid_nav_prefs_v1"
    private const val KEY_DIFFUSION = "diffusion"
    private const val KEY_REFRACTION = "refraction_enabled"
    private const val KEY_KEEP_EXPANDED = "keep_tabs_expanded"

    const val DEFAULT_DIFFUSION = 0.5f
    const val DEFAULT_REFRACTION = true
    const val DEFAULT_KEEP_EXPANDED = false

    @Volatile
    private var hydrated = false

    private val _diffusion = MutableStateFlow(DEFAULT_DIFFUSION)
    val diffusion: StateFlow<Float> = _diffusion.asStateFlow()

    private val _refractionEnabled = MutableStateFlow(DEFAULT_REFRACTION)
    val refractionEnabled: StateFlow<Boolean> = _refractionEnabled.asStateFlow()

    private val _keepTabsExpanded = MutableStateFlow(DEFAULT_KEEP_EXPANDED)
    val keepTabsExpanded: StateFlow<Boolean> = _keepTabsExpanded.asStateFlow()

    /** Matches LiquidDroid's normalizeGlassDiffusion: NaN -> 0.5f, otherwise clamped to 0f..1f. */
    fun normalizeDiffusion(raw: Float): Float =
        if (raw.isNaN() || raw.isInfinite()) DEFAULT_DIFFUSION else raw.coerceIn(0f, 1f)

    fun hydrate(context: Context) {
        if (hydrated) return
        synchronized(this) {
            if (hydrated) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _diffusion.value = normalizeDiffusion(prefs.getFloat(KEY_DIFFUSION, DEFAULT_DIFFUSION))
            _refractionEnabled.value = prefs.getBoolean(KEY_REFRACTION, DEFAULT_REFRACTION)
            _keepTabsExpanded.value = prefs.getBoolean(KEY_KEEP_EXPANDED, DEFAULT_KEEP_EXPANDED)
            hydrated = true
        }
    }

    fun setDiffusion(context: Context, value: Float) {
        val normalized = normalizeDiffusion(value)
        _diffusion.value = normalized
        hydrated = true
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_DIFFUSION, normalized)
            .apply()
    }

    fun setRefractionEnabled(context: Context, enabled: Boolean) {
        _refractionEnabled.value = enabled
        hydrated = true
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_REFRACTION, enabled)
            .apply()
    }

    fun setKeepTabsExpanded(context: Context, keepExpanded: Boolean) {
        _keepTabsExpanded.value = keepExpanded
        hydrated = true
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_KEEP_EXPANDED, keepExpanded)
            .apply()
    }
}
