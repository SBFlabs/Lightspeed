package com.sbf.lightspeed.system

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.RequiresApi

/**
 * Encapsulates tactical perimeter glow animation state, value animator lifecycle,
 * and invalidate dispatch across overlay windows.
 */
class OverlayGlowDelegate(
    private val hostView: View,
    private val onInvalidate: () -> Unit = { hostView.invalidate() }
) {
    var glowFraction: Float = 0f
        internal set

    private var glowAnimator: ValueAnimator? = null

    fun triggerGlow(context: Context, durationMs: Long = -1L) {
        hostView.post {
            val effectiveDuration = if (durationMs > 0L) durationMs else LightspeedPreferences.getDeflectorGlowDurationMs(context)
            glowAnimator?.cancel()
            glowAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = effectiveDuration
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    glowFraction = anim.animatedValue as Float
                    onInvalidate()
                }
                start()
            }
        }
    }

    fun cancel() {
        glowAnimator?.cancel()
        glowFraction = 0f
    }
}

/**
 * Singleton AGSL RuntimeShader cache for progressive top/bottom Cruise backdrop vignette blur.
 */
object ProgressiveAgslShaderCache {
    private const val AGSL_FALLBACK_SOURCE = """
        uniform shader inputTexture;
        uniform float2 viewSize;
        uniform float topBlurHeight;
        uniform float bottomBlurHeight;
        uniform float headerBlurActive;

        half4 main(float2 fragCoord) {
            if (headerBlurActive > 0.5) {
                float blurAlpha = 0.0;
                float safeTop = max(topBlurHeight, 1.0);
                float safeBottom = max(bottomBlurHeight, 1.0);
                float safeViewH = max(viewSize.y, 1.0);
                if (fragCoord.y < safeTop) {
                    blurAlpha = 1.0 - (fragCoord.y / safeTop);
                } else if (fragCoord.y > safeViewH - safeBottom) {
                    blurAlpha = (fragCoord.y - (safeViewH - safeBottom)) / safeBottom;
                }
                if (blurAlpha > 0.0) {
                    blurAlpha = clamp(blurAlpha, 0.0, 1.0);
                    float fadeProgress = pow(max(blurAlpha, 0.0001), 1.3);
                    float radius = blurAlpha * 24.0;
                    half4 color = half4(0.0, 0.0, 0.0, 0.0);
                    color += inputTexture.eval(fragCoord) * half(0.22);
                    color += inputTexture.eval(fragCoord + float2(0.0, radius * 0.55)) * half(0.13);
                    color += inputTexture.eval(fragCoord - float2(0.0, radius * 0.55)) * half(0.13);
                    color += inputTexture.eval(fragCoord + float2(radius * 0.55, 0.0)) * half(0.13);
                    color += inputTexture.eval(fragCoord - float2(radius * 0.55, 0.0)) * half(0.13);
                    color += inputTexture.eval(fragCoord + float2(radius * 0.38, radius * 0.38)) * half(0.065);
                    color += inputTexture.eval(fragCoord - float2(radius * 0.38, radius * 0.38)) * half(0.065);
                    color += inputTexture.eval(fragCoord + float2(-radius * 0.38, radius * 0.38)) * half(0.065);
                    color += inputTexture.eval(fragCoord + float2(radius * 0.38, -radius * 0.38)) * half(0.065);
                    half4 deepSpaceVoid = half4(0.022, 0.018, 0.035, 1.0);
                    return mix(color, deepSpaceVoid, half(fadeProgress * 0.88));
                }
            }
            return inputTexture.eval(fragCoord);
        }
    """

    private var agslSource: String = AGSL_FALLBACK_SOURCE
    @Volatile private var shaderFailed = false
    @Volatile private var shaderInstance: RuntimeShader? = null

    fun loadAgslSource(context: Context): String = try {
        context.assets.open("shaders/deflector_pill.agsl").bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        AGSL_FALLBACK_SOURCE
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun getProgressiveShader(context: Context): RuntimeShader {
        if (shaderFailed) throw IllegalStateException("AGSL RuntimeShader creation previously failed")
        return shaderInstance ?: synchronized(this) {
            if (shaderFailed) throw IllegalStateException("AGSL RuntimeShader creation previously failed")
            shaderInstance ?: run {
                agslSource = loadAgslSource(context)
                try {
                    RuntimeShader(agslSource).also { shaderInstance = it }
                } catch (e: Exception) {
                    shaderFailed = true
                    Log.e("LightspeedBlur", "AGSL RuntimeShader creation failed", e)
                    throw e
                }
            }
        }
    }

    val progressiveShader: RuntimeShader
        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        get() = shaderInstance ?: synchronized(this) {
            shaderInstance ?: RuntimeShader(agslSource).also { shaderInstance = it }
        }
}
