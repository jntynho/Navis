package com.example.ui.components.glass

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Optical shader port of LiquidDroid's `library/glass/src/lens.wgsl` into Android AGSL.
 * Renders circular-sag edge refraction sheen, directional `edge_gloss` specular highlight,
 * lower return reflection, and diffusion-driven glass veil/tint over the blurred Haze surface.
 *
 * Uses `uniform float4 uTintColor` (avoiding `setColorUniform` / `layout(color)` driver traps)
 * and wraps both shader compilation and drawing in safe guards so it can never crash on any
 * Android version or GPU driver.
 */
internal object LiquidDroidGlassShader {

    private const val TAG = "LiquidDroidGlassShader"
    private val sharedPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    private const val CAPSULE_AGSL = """
        uniform float2 uSize;
        uniform float uDensity;
        uniform float uRadius;
        uniform float uDark;
        uniform float uDiffusion;
        uniform float uRefraction;
        uniform float2 uContactPx;
        uniform float uContactStrength;
        uniform float4 uTintColor;

        float edgeGloss(float depth, float vertical, float pixel) {
            if (depth >= 8.0) { return 0.0; }
            float fall = clamp(0.5 + (1.0 - depth) / max(pixel, 0.0001), 0.0, 1.0);
            float direct = (depth < 1.0) ? fall * (1.0 - 0.75 * max(0.0, depth)) : 0.0;
            float keyLobe = direct * clamp((vertical - 0.173648) / 0.826352, 0.0, 1.0);
            float diffuse = clamp((vertical - 0.615661) / 0.384339, 0.0, 1.0) * clamp(1.0 - depth * 0.125, 0.0, 1.0);
            return min(1.0, keyLobe + diffuse / (1.0 + 11.333333 * (1.0 - diffuse)));
        }

        float rolloff(float distance, float height) {
            float v = 1.0 - clamp(distance / max(0.0001, height), 0.0, 1.0);
            return (v * v) / (1.0 + sqrt(max(0.0, 1.0 - v * v)));
        }

        half4 main(float2 fragCoord) {
            float safeDensity = max(uDensity, 0.001);
            float2 halfSize = (uSize * 0.5) / safeDensity;
            float2 local = fragCoord / safeDensity - halfSize;
            float r = clamp(uRadius, 0.0, max(0.001, min(halfSize.x, halfSize.y)));
            float2 q = abs(local) - halfSize + float2(r);
            float2 outward = max(q, float2(0.0));
            float len = length(outward);
            float inside = r - len - min(max(q.x, q.y), 0.0);

            float2 axial = (q.x >= q.y) ? float2(1.0, 0.0) : float2(0.0, 1.0);
            float2 sgn = float2(local.x >= 0.0 ? 1.0 : -1.0, local.y >= 0.0 ? 1.0 : -1.0);
            float2 nrm = sgn * ((len > 0.0001) ? (outward / max(len, 0.0001)) : axial);
            float pixel = max(abs(nrm.x) + abs(nrm.y), 0.0001) / safeDensity;
            float mask = clamp(0.5 + inside / pixel, 0.0, 1.0);
            if (mask <= 0.0) { return half4(0.0); }

            float halfShort = max(0.001, min(halfSize.x, halfSize.y));
            float bevel = max(0.001, min(0.5 * halfShort, 18.0));
            float sag = rolloff(inside, bevel);
            float t = 1.0 - clamp(inside / bevel, 0.0, 1.0);
            float t2 = t * t;

            float spot = 0.0;
            float front = 0.0;
            if (uContactStrength > 0.001) {
                float2 delta = (uContactPx - fragCoord) / safeDensity;
                float reach = max(0.5, min(1.5 * halfShort, 80.0));
                float d2 = dot(delta, delta) / (reach * reach);
                float weight = exp2(-0.564 * d2) * (1.0 - smoothstep(3.5, 5.0, d2));
                spot = uContactStrength * weight;
                front = spot * clamp(0.5 - dot(nrm, delta) / reach, 0.0, 1.0);
            }

            float clearAlpha = mix(0.08, 0.14, uDark);
            float midAlpha = mix(0.42, 0.48, uDark);
            float maxAlpha = mix(0.76, 0.80, uDark);
            float veil = (uDiffusion < 0.5)
                ? mix(clearAlpha, midAlpha, uDiffusion * 2.0)
                : mix(midAlpha, maxAlpha, (uDiffusion - 0.5) * 2.0);

            float vertical = abs(nrm.y);
            float rimGloss = edgeGloss(max(0.0, inside), vertical, pixel) * mix(0.65, 1.0, uRefraction);
            float refractBand = sag * uRefraction * mix(0.28, 0.14, uDiffusion);
            float upperLight = clamp(-nrm.y, 0.0, 1.0) * t2 * mix(0.22, 0.10, uDark) * uRefraction;
            float lowerShade = clamp(nrm.y, 0.0, 1.0) * t2 * mix(0.07, 0.14, uDark);

            float3 milk = mix(float3(1.0), float3(0.092, 0.096, 0.115), uDark);
            float3 col = mix(milk, uTintColor.rgb, mix(0.06, 0.22, uDiffusion));
            col += float3(1.0) * (rimGloss * mix(0.42, 0.24, uDark) + upperLight + refractBand * mix(0.5, 0.28, uDark));
            col -= float3(lowerShade);

            float lit = clamp(spot * 0.16 + front * (0.29 * t2 * t2 + 0.23 * rimGloss), 0.0, 1.0);
            col = mix(col, float3(1.0), lit * mix(0.55, 0.35, uDark));

            float alpha = clamp(veil + rimGloss * mix(0.32, 0.22, uDark) + lit * 0.24 + refractBand * 0.18, 0.0, 0.94);
            float hairline = clamp(0.5 + (1.0 - inside) / pixel, 0.0, 1.0) * mask;
            float rimAlpha = hairline * mix(0.42, 0.22, uDark) * (0.6 + 0.4 * abs(nrm.y));
            alpha = max(alpha, rimAlpha);
            col = clamp(col, float3(0.0), float3(1.0));
            float outA = alpha * mask;
            return half4(half3(col * outA), half(outA));
        }
    """

    private const val LENS_AGSL = """
        uniform float2 uSize;
        uniform float uDensity;
        uniform float uRadius;
        uniform float uLift;
        uniform float uDark;
        uniform float uRefraction;

        float edgeGloss(float depth, float vertical, float pixel) {
            if (depth >= 8.0) { return 0.0; }
            float fall = clamp(0.5 + (1.0 - depth) / max(pixel, 0.0001), 0.0, 1.0);
            float direct = (depth < 1.0) ? fall * (1.0 - 0.75 * max(0.0, depth)) : 0.0;
            float keyLobe = direct * clamp((vertical - 0.173648) / 0.826352, 0.0, 1.0);
            float diffuse = clamp((vertical - 0.615661) / 0.384339, 0.0, 1.0) * clamp(1.0 - depth * 0.125, 0.0, 1.0);
            return min(1.0, keyLobe + diffuse / (1.0 + 11.333333 * (1.0 - diffuse)));
        }

        float rolloff(float distance, float height) {
            float v = 1.0 - clamp(distance / max(0.0001, height), 0.0, 1.0);
            return (v * v) / (1.0 + sqrt(max(0.0, 1.0 - v * v)));
        }

        half4 main(float2 fragCoord) {
            float safeDensity = max(uDensity, 0.001);
            float2 halfSize = (uSize * 0.5) / safeDensity;
            float2 local = fragCoord / safeDensity - halfSize;
            float r = clamp(uRadius, 0.0, max(0.001, min(halfSize.x, halfSize.y)));
            float2 q = abs(local) - halfSize + float2(r);
            float2 outward = max(q, float2(0.0));
            float len = length(outward);
            float inside = r - len - min(max(q.x, q.y), 0.0);

            float2 axial = (q.x >= q.y) ? float2(1.0, 0.0) : float2(0.0, 1.0);
            float2 sgn = float2(local.x >= 0.0 ? 1.0 : -1.0, local.y >= 0.0 ? 1.0 : -1.0);
            float2 nrm = sgn * ((len > 0.0001) ? (outward / max(len, 0.0001)) : axial);
            float pixel = max(abs(nrm.x) + abs(nrm.y), 0.0001) / safeDensity;
            float mask = clamp(0.5 + inside / pixel, 0.0, 1.0);
            if (mask <= 0.0) { return half4(0.0); }

            float strength = clamp(uLift, 0.0, 1.0);
            float depth = inside + 0.666667;
            float strip = clamp(0.5 + depth / pixel, 0.0, 1.0) * clamp(0.5 + (1.0 - depth) / pixel, 0.0, 1.0);
            float sideBoost = max(0.666667, (abs(nrm.x) + 0.5) * 0.666667);
            float rimKey = strip * ((depth >= 1.0) ? 0.0 : (1.0 - 0.75 * max(0.0, depth))) * strength * sideBoost;

            float glint = edgeGloss(max(0.0, inside), abs(nrm.y), pixel) * strength * mix(0.5, 1.0, uRefraction);
            float sag = rolloff(inside, max(1.0, 2.0 * halfSize.y * 0.18 * strength)) * uRefraction * strength;

            float restingAlpha = mix(0.12, 0.16, uDark);
            float liftedAlpha = mix(0.18, 0.24, uDark);
            float bodyAlpha = mix(restingAlpha, liftedAlpha, strength);

            float3 col = float3(1.0);
            float alpha = clamp(bodyAlpha + glint * 0.36 + rimKey * 0.38 + sag * 0.12, 0.0, 0.82) * mask;
            return half4(half3(col * alpha), half(alpha));
        }
    """

    fun createCapsuleShader(): Any? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return try {
            RuntimeShader(CAPSULE_AGSL)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to compile capsule AGSL shader, using Canvas fallback", t)
            null
        }
    }

    fun createLensShader(): Any? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return try {
            RuntimeShader(LENS_AGSL)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to compile lens AGSL shader, using Canvas fallback", t)
            null
        }
    }

    /** Draws the optical glass capsule surface using AGSL on API 33+ or matching Brush fallback below. */
    fun DrawScope.drawGlassCapsuleSurface(
        shader: Any?,
        isDark: Boolean,
        diffusion: Float,
        refractionEnabled: Boolean,
        contactPos: Offset,
        contactStrength: Float,
        tintColor: Color,
    ) {
        if (size.width <= 0f || size.height <= 0f) return
        val safeDiffusion = LiquidDroidNavPreferences.normalizeDiffusion(diffusion)
        val radiusDp = min(size.width, size.height) * 0.5f / density.coerceAtLeast(0.001f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shader is RuntimeShader) {
            val drawn = try {
                shader.setFloatUniform("uSize", size.width, size.height)
                shader.setFloatUniform("uDensity", density.coerceAtLeast(0.001f))
                shader.setFloatUniform("uRadius", radiusDp)
                shader.setFloatUniform("uDark", if (isDark) 1f else 0f)
                shader.setFloatUniform("uDiffusion", safeDiffusion)
                shader.setFloatUniform("uRefraction", if (refractionEnabled) 1f else 0f)
                shader.setFloatUniform(
                    "uContactPx",
                    if (contactPos.x.isFinite()) contactPos.x else 0f,
                    if (contactPos.y.isFinite()) contactPos.y else 0f,
                )
                shader.setFloatUniform("uContactStrength", contactStrength.coerceIn(0f, 1f))
                shader.setFloatUniform(
                    "uTintColor",
                    tintColor.red,
                    tintColor.green,
                    tintColor.blue,
                    tintColor.alpha,
                )
                sharedPaint.shader = shader
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, sharedPaint)
                }
                sharedPaint.shader = null
                true
            } catch (t: Throwable) {
                sharedPaint.shader = null
                Log.w(TAG, "AGSL capsule draw failed, falling back to Canvas", t)
                false
            }
            if (drawn) return
        }
        drawCapsuleFallback(isDark, safeDiffusion, refractionEnabled, tintColor)
    }

    private fun DrawScope.drawCapsuleFallback(
        isDark: Boolean,
        diffusion: Float,
        refractionEnabled: Boolean,
        tintColor: Color,
    ) {
        val alpha = when {
            diffusion < 0.5f -> lerp(if (isDark) 0.14f else 0.08f, if (isDark) 0.48f else 0.42f, diffusion * 2f)
            else -> lerp(if (isDark) 0.48f else 0.42f, if (isDark) 0.80f else 0.76f, (diffusion - 0.5f) * 2f)
        }
        val milk = if (isDark) Color(0xFF17181D) else Color.White
        val blended = androidx.compose.ui.graphics.lerp(milk, tintColor, if (diffusion < 0.5f) 0.08f else 0.22f)
        drawRect(color = blended.copy(alpha = alpha))
        if (refractionEnabled) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (isDark) 0.16f else 0.36f),
                        Color.Transparent,
                        Color.Black.copy(alpha = if (isDark) 0.12f else 0.05f),
                    )
                )
            )
        }
        drawRoundRect(
            color = Color.White.copy(alpha = if (isDark) 0.20f else 0.52f),
            topLeft = Offset(0.5f, 0.5f),
            size = Size((size.width - 1f).coerceAtLeast(0f), (size.height - 1f).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(size.height / 2f),
            style = Stroke(width = 1.dp.toPx()),
        )
    }

    /** Draws the lifted moving glass lens capsule inside the navigation bar. */
    fun DrawScope.drawMovingGlassLens(
        shader: Any?,
        isDark: Boolean,
        lift: Float,
        refractionEnabled: Boolean,
    ) {
        if (size.width <= 0f || size.height <= 0f) return
        val safeLift = lift.coerceIn(0f, 1.15f)
        val radiusDp = min(size.width, size.height) * 0.5f / density.coerceAtLeast(0.001f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shader is RuntimeShader) {
            val drawn = try {
                shader.setFloatUniform("uSize", size.width, size.height)
                shader.setFloatUniform("uDensity", density.coerceAtLeast(0.001f))
                shader.setFloatUniform("uRadius", radiusDp)
                shader.setFloatUniform("uLift", safeLift)
                shader.setFloatUniform("uDark", if (isDark) 1f else 0f)
                shader.setFloatUniform("uRefraction", if (refractionEnabled) 1f else 0f)
                sharedPaint.shader = shader
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, sharedPaint)
                }
                sharedPaint.shader = null
                true
            } catch (t: Throwable) {
                sharedPaint.shader = null
                Log.w(TAG, "AGSL lens draw failed, falling back to Canvas", t)
                false
            }
            if (drawn) return
        }
        val s = safeLift.coerceIn(0f, 1f)
        drawRoundRect(
            color = Color.White.copy(alpha = lerp(if (isDark) 0.14f else 0.18f, if (isDark) 0.24f else 0.30f, s)),
            cornerRadius = CornerRadius(size.height / 2f),
        )
        if (s > 0.02f) {
            drawRoundRect(
                color = Color.White.copy(alpha = 0.45f * s),
                cornerRadius = CornerRadius(size.height / 2f),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
    }

    /** Computes backdrop blur radius matching LiquidDroid diffusion range (0% Clear -> 50% 12.25dp -> 100% 24dp). */
    fun backdropBlurDp(diffusion: Float): Float {
        val d = LiquidDroidNavPreferences.normalizeDiffusion(diffusion)
        return if (d < 0.5f) {
            lerp(2.0f, 12.25f, d * 2f)
        } else {
            lerp(12.25f, 24.0f, (d - 0.5f) * 2f)
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
