package com.liquidhaz.kotlin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import kotlin.math.abs

/**
 * Hardware-accelerated capsule glass view for Android API 33+.
 * Samples a shared half-resolution backdrop strip captured from the content
 * behind the navbar so both the pill and lifted lens refract real pixels.
 */
class LiquidHazGlassView(
    context: Context,
    private val isDroplet: Boolean,
) : View(context) {

    var blurRadiusDp: Float = 2.7f
        set(value) {
            if (field != value) {
                field = value
                effectDirty = true
                invalidate()
            }
        }
    var glowStrength: Float = 0.65f
        set(value) {
            if (field != value) {
                field = value
                effectDirty = true
                invalidate()
            }
        }
    var isDark: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                effectDirty = true
                invalidate()
            }
        }
    var backdropProvider: (() -> Pair<Bitmap?, Int>)? = null

    private var shader: RuntimeShader? = null
    private val effectNode: RenderNode? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RenderNode("LiquidHazGlass") else null
    private var cachedEffect: RenderEffect? = null
    private var effectDirty = true
    private var lastW = -1
    private var lastH = -1

    private val srcRect = Rect()
    private val dstRect = Rect()
    private val loc = IntArray(2)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    init {
        setWillNotDraw(false)
        setBackgroundColor(Color.TRANSPARENT)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val pair = backdropProvider?.invoke()
        val bmp = pair?.first
        val originY = pair?.second ?: 0
        val node = effectNode

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            bmp != null && !bmp.isRecycled && node != null && canvas.isHardwareAccelerated
        ) {
            val activeShader = shader ?: try {
                RuntimeShader(GLASS_SHADER_AGSL).also { shader = it }
            } catch (_: Throwable) {
                null
            }
            if (activeShader != null) {
                getLocationOnScreen(loc)
                val sx = loc[0] / CAPTURE_SCALE
                val sy = (loc[1] - originY) / CAPTURE_SCALE
                val sr = (loc[0] + w) / CAPTURE_SCALE
                val sb = (loc[1] + h - originY) / CAPTURE_SCALE
                srcRect.set(
                    sx.coerceIn(0, bmp.width),
                    sy.coerceIn(0, bmp.height),
                    sr.coerceIn(0, bmp.width),
                    sb.coerceIn(0, bmp.height),
                )
                dstRect.set(0, 0, w, h)
                node.setPosition(0, 0, w, h)
                val rec = node.beginRecording()
                if (srcRect.width() > 0 && srcRect.height() > 0) {
                    rec.drawBitmap(bmp, srcRect, dstRect, null)
                }
                node.endRecording()

                if (effectDirty || cachedEffect == null || w != lastW || h != lastH) {
                    val density = resources.displayMetrics.density
                    activeShader.setFloatUniform("resolution", w.toFloat(), h.toFloat())
                    activeShader.setFloatUniform("density", density)
                    activeShader.setFloatUniform("glowStrength", glowStrength)
                    activeShader.setFloatUniform("isDroplet", if (isDroplet) 1f else 0f)
                    activeShader.setFloatUniform("lightMode", if (isDark) 0f else 1f)
                    val material = RenderEffect.createRuntimeShaderEffect(activeShader, "backdrop")
                    val blurPx = (blurRadiusDp * density).coerceAtLeast(0f)
                    cachedEffect = if (blurPx > 0f) {
                        val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                        RenderEffect.createChainEffect(material, blur)
                    } else {
                        material
                    }
                    node.setRenderEffect(cachedEffect)
                    effectDirty = false
                    lastW = w
                    lastH = h
                }
                canvas.drawRenderNode(node)
                return
            }
        }

        // Clean fallback for API < 33 or before first capture frame.
        fallbackPaint.color = if (isDark) Color.argb(115, 28, 28, 32) else Color.argb(175, 245, 245, 250)
        val r = h / 2f
        canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, fallbackPaint)
    }

    companion object {
        const val CAPTURE_SCALE = 2
    }
}

private const val GLASS_SHADER_AGSL = """
uniform shader backdrop;
uniform float2 resolution;
uniform float density;
uniform float glowStrength;
uniform float isDroplet;
uniform float lightMode;

float sdCapsule(float2 p, float2 halfSize, float radius) {
    float2 q = float2(max(abs(p.x) - halfSize.x + radius, 0.0), p.y);
    return length(q) - radius;
}

half4 main(float2 position) {
    float2 halfSize = resolution * 0.5;
    float2 local = position - halfSize;
    float radius = halfSize.y;
    float d = sdCapsule(local, halfSize, radius);
    float coverage = 1.0 - smoothstep(-0.5, 0.5, d);
    if (coverage <= 0.0) return half4(0.0);

    float2 capQ = float2(max(abs(local.x) - halfSize.x + radius, 0.0), local.y);
    float distC = length(capQ);
    float2 n2 = float2(capQ.x * sign(local.x), capQ.y) / max(distC, 0.001);
    float depthDp = max(-d, 0.0) / max(density, 0.5);

    if (isDroplet > 0.5) {
        float bevelH = 11.2;
        float bevelShift = 0.0;
        if (depthDp < bevelH) {
            float tb = (bevelH - depthDp) / bevelH;
            bevelShift = min((bevelH - depthDp) / sqrt(max(0.002, 1.0 - tb * tb)), 30.0);
        }
        float2 uv = clamp(position + n2 * (bevelShift * density * 0.26 * (glowStrength > 0.0 ? 1.0 : 0.0)), float2(0.0), resolution - 1.0);
        half3 tr = backdrop.eval(uv).rgb;
        half lum = dot(tr, half3(0.2126, 0.7152, 0.0722));
        half3 vib = clamp(mix(half3(lum), tr, 1.18), 0.0, 1.0);
        half3 base = mix(mix(vib, half3(0.094, 0.094, 0.11), 0.28), mix(vib, half3(1.0), 0.42), half(lightMode));

        float rimLight = ((22.0 / 255.0) + (40.0 / 255.0) * abs(n2.y)) * exp(-max(depthDp - 0.5, 0.0) / 0.6);
        half3 col = base + half3(mix(0.04, 0.015, lightMode)) + half3(rimLight);
        float ring = 1.0 - abs(depthDp - 0.65) / 0.65;
        if (ring > 0.0) col *= 1.0 - 0.30 * min(ring, 1.0);

        float darkMode = 1.0 - lightMode;
        if (darkMode > 0.01) {
            float2 tlDir = float2(-0.7508, -0.6605);
            float2 brDir = float2(0.7508, 0.6605);
            float diagSpec = 0.34 + 0.66 * max(pow(max(clamp(dot(n2, tlDir), 0.0, 1.0), 0.0001), 1.35), pow(max(clamp(dot(n2, brDir), 0.0, 1.0), 0.0001), 1.8) * 0.85);
            float hDist = depthDp / 0.85;
            col += half3(1.0) * exp(-(hDist * hDist)) * diagSpec * (0.28 + 0.26 * glowStrength) * half(darkMode);
        }
        return half4(clamp(col, 0.0, 1.0) * coverage, coverage);
    }

    float rimBand = max(28.0, radius * 1.4);
    float rim = 1.0 - clamp(-d / rimBand, 0.0, 1.0);
    float bend = rim * rim;
    float2 uv = clamp(position - n2 * (bend * 11.1 * density * (glowStrength > 0.0 ? 1.0 : 0.0)), float2(0.0), resolution - 1.0);
    half3 refracted = backdrop.eval(uv).rgb;
    half3 baseSample = backdrop.eval(clamp(position, float2(0.0), resolution - 1.0)).rgb;
    half3 transmitted = mix(baseSample, refracted, bend);
    half lum = dot(transmitted, half3(0.2126, 0.7152, 0.0722));
    half3 vib = clamp(mix(half3(lum), transmitted, mix(1.38, 1.22, lightMode)), 0.0, 1.0);

    float2 tlDir = float2(-0.7508, -0.6605);
    float2 brDir = float2(0.7508, 0.6605);
    float diagSpec = 0.28 + 0.72 * max(pow(max(clamp(dot(n2, tlDir), 0.0, 1.0), 0.0001), 1.35), pow(max(clamp(dot(n2, brDir), 0.0, 1.0), 0.0001), 1.8) * 0.85);

    if (lightMode > 0.5) {
        half3 lightSurface = clamp(mix(half3(lum), transmitted, 2.05) * 0.45 + half3(0.50), 0.0, 1.0);
        float hDist = depthDp / 0.75;
        float hair = exp(-(hDist * hDist)) * (0.35 + 0.65 * diagSpec) * 0.24;
        float oDist = (depthDp - 0.55) / 0.55;
        float outline = exp(-(oDist * oDist)) * 0.16;
        return half4(clamp(lightSurface + half3(hair) - half3(outline), 0.0, 1.0) * coverage, coverage);
    }

    half3 surface = mix(vib, half3(0.094, 0.094, 0.11), 0.14);
    float hDist = depthDp / 0.85;
    float hair = exp(-(hDist * hDist)) * diagSpec * (0.22 + 0.26 * glowStrength);
    half3 col = surface + half3(hair);
    return half4(clamp(col, 0.0, 1.0) * coverage, coverage);
}
"""
