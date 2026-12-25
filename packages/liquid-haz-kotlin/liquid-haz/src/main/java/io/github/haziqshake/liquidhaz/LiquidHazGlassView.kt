package io.github.haziqshake.liquidhaz

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver

/**
 * Holds a reference to the sibling content container View (which must NOT
 * contain the navbar overlay) and notifies registered [LiquidHazGlassView]
 * instances to redraw on every frame so they record the live GPU content
 * directly into their hardware [RenderNode].
 */
class LiveBackdropCapture(val sourceView: View) : ViewTreeObserver.OnPreDrawListener {
    private val listeners = mutableListOf<View>()
    private var attached = false

    fun registerListener(view: View) {
        if (!listeners.contains(view)) listeners.add(view)
        if (!attached) {
            sourceView.viewTreeObserver.addOnPreDrawListener(this)
            attached = true
        }
    }

    fun unregisterListener(view: View) {
        listeners.remove(view)
        if (listeners.isEmpty() && attached) {
            if (sourceView.viewTreeObserver.isAlive) {
                sourceView.viewTreeObserver.removeOnPreDrawListener(this)
            }
            attached = false
        }
    }

    fun invalidate() {
        for (i in listeners.indices) {
            listeners[i].postInvalidateOnAnimation()
        }
    }

    override fun onPreDraw(): Boolean {
        for (i in listeners.indices) {
            listeners[i].postInvalidateOnAnimation()
        }
        return true
    }

    fun dispose() {
        if (attached && sourceView.viewTreeObserver.isAlive) {
            sourceView.viewTreeObserver.removeOnPreDrawListener(this)
        }
        attached = false
        listeners.clear()
    }
}

/**
 * Hardware-accelerated capsule glass view for Android API 33+.
 * Records the sibling contentView directly into its RenderNode for live
 * GPU refraction with full Liquid Haz optics. Falls back to a translucent
 * capsule on Android API 26..32 or software-rendered canvases.
 */
class LiquidHazGlassView(
    context: Context,
    private val isDroplet: Boolean,
) : View(context) {

    var capture: LiveBackdropCapture? = null
        set(value) {
            if (field === value) return
            field?.unregisterListener(this)
            field = value
            if (isAttachedToWindow) value?.registerListener(this)
            invalidate()
        }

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
    var edgeLight: Float = 0.85f
        set(value) {
            if (field != value) {
                field = value
                effectDirty = true
                invalidate()
            }
        }
    var tintMix: Float = 0.10f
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

    private var shader: RuntimeShader? = null
    private val effectNode: RenderNode? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RenderNode("LiquidHazGlass") else null
    private var cachedEffect: RenderEffect? = null
    private var effectDirty = true
    private var lastW = -1
    private var lastH = -1

    private val loc = IntArray(2)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    init {
        setWillNotDraw(false)
        setBackgroundColor(Color.TRANSPARENT)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        capture?.registerListener(this)
    }

    override fun onDetachedFromWindow() {
        capture?.unregisterListener(this)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val cap = capture
        val srcView = cap?.sourceView
        val node = effectNode

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            srcView != null && srcView.width > 0 && srcView.height > 0 &&
            node != null && canvas.isHardwareAccelerated
        ) {
            val activeShader = shader ?: try {
                RuntimeShader(GLASS_SHADER_AGSL).also { shader = it }
            } catch (_: Throwable) {
                null
            }
            if (activeShader != null) {
                getLocationOnScreen(loc)
                val vx = loc[0]
                val vy = loc[1]
                srcView.getLocationOnScreen(loc)
                val dx = (loc[0] - vx).toFloat()
                val dy = (loc[1] - vy).toFloat()

                node.setPosition(0, 0, w, h)
                val rec = node.beginRecording()
                rec.save()
                rec.translate(dx, dy)
                rec.clipRect(-dx, -dy, w - dx, h - dy)
                srcView.draw(rec)
                rec.restore()
                node.endRecording()

                if (effectDirty || cachedEffect == null || w != lastW || h != lastH) {
                    val density = resources.displayMetrics.density
                    activeShader.setFloatUniform("resolution", w.toFloat(), h.toFloat())
                    activeShader.setFloatUniform("density", density)
                    activeShader.setFloatUniform("glowStrength", glowStrength)
                    activeShader.setFloatUniform("edgeLight", edgeLight)
                    activeShader.setFloatUniform("tintMix", tintMix)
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

        fallbackPaint.color = if (isDark) Color.argb(115, 28, 28, 32) else Color.argb(175, 245, 245, 250)
        val r = h / 2f
        canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, fallbackPaint)
    }
}

private const val GLASS_SHADER_AGSL = """
uniform shader backdrop;
uniform float2 resolution;
uniform float density;
uniform float glowStrength;
uniform float edgeLight;
uniform float tintMix;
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

    // Analytic outward capsule normal.
    float2 capQ = float2(max(abs(local.x) - halfSize.x + radius, 0.0), local.y);
    float distC = length(capQ);
    float2 n2 = float2(capQ.x * sign(local.x), capQ.y) / max(distC, 0.001);
    float depthDp = max(-d, 0.0) / max(density, 0.5);

    float2 tlDir = float2(-0.7508, -0.6605);
    float2 brDir = float2(0.7508, 0.6605);
    float rimTL = clamp(dot(n2, tlDir), 0.0, 1.0);
    float rimBR = clamp(dot(n2, brDir), 0.0, 1.0);

    if (isDroplet > 0.5) {
        float bevelH = 11.2;
        float bevelShift = 0.0;
        if (depthDp < bevelH) {
            float tb = (bevelH - depthDp) / bevelH;
            bevelShift = min((bevelH - depthDp) / sqrt(max(0.002, 1.0 - tb * tb)), 30.0);
        }
        float bendGateD = glowStrength <= 0.0 ? 0.0 : 1.0;
        float2 uv = clamp(position + n2 * (bevelShift * density * 0.26 * bendGateD), float2(0.0), resolution - 1.0);
        half3 tr = backdrop.eval(uv).rgb;
        half lum = dot(tr, half3(0.2126, 0.7152, 0.0722));
        half3 vib = clamp(mix(half3(lum), tr, 1.18), 0.0, 1.0);
        half3 base = mix(mix(vib, half3(0.094, 0.094, 0.11), 0.28), mix(vib, half3(1.0), 0.42), half(lightMode));

        // Rounded-end shade (0.05 across 8dp).
        float endBand = 1.0 - smoothstep(5.6, 8.0, depthDp);
        float endShade = 1.0 - 0.05 * abs(n2.x) * endBand;
        half brightLift = mix(10.0 / 255.0, 4.0 / 255.0, half(lightMode));
        half3 col = base * endShade + half3(brightLift);

        // Vertical-biased inner rim highlight right inside the dark ring.
        float pastRing = depthDp - 0.5;
        if (pastRing >= 0.0) {
            float rimLight = ((22.0 / 255.0) + (40.0 / 255.0) * abs(n2.y)) * exp(-pastRing / 0.6);
            col += half3(rimLight);
        }

        // Crisp dark inner outline ring (OUTLINE = 0.30).
        float ring = 1.0 - abs(depthDp - 0.65) / 0.65;
        if (ring > 0.0) col *= 1.0 - 0.30 * min(ring, 1.0);

        // Dark-mode Fresnel hairline edge light + dual-corner specular sheen.
        float darkMode = 1.0 - lightMode;
        if (darkMode > 0.01 && edgeLight > 0.01) {
            float diagSpec = 0.34 + 0.66 * max(pow(max(rimTL, 0.0001), 1.35), pow(max(rimBR, 0.0001), 1.8) * 0.85);
            float sheenD = exp(-0.10 * depthDp - 0.24 * depthDp * depthDp);
            float hDist = depthDp / 0.85;
            float hairD = exp(-(hDist * hDist));
            col += mix(half3(1.0), vib, 0.22) * sheenD * diagSpec * 0.28 * edgeLight * darkMode;
            col += half3(1.0) * hairD * diagSpec * (0.28 + 0.26 * edgeLight) * darkMode;
        }
        return half4(clamp(col, 0.0, 1.0) * coverage, coverage);
    }

    // Wide lens refraction band + soft mirror band near the rim.
    float lensW = max(28.0, radius * 1.4);
    float reflW = max(14.0, min(halfSize.x, halfSize.y) * 0.7);
    float rim = 1.0 - clamp(-d / lensW, 0.0, 1.0);
    float edgeBand = 1.0 - clamp(-d / reflW, 0.0, 1.0);

    // Wide-epsilon medial-axis confidence fade prevents a center seam.
    float e = clamp(lensW * 0.3, 1.0, 16.0);
    float gx = sdCapsule(local + float2(e, 0.0), halfSize, radius)
             - sdCapsule(local - float2(e, 0.0), halfSize, radius);
    float gy = sdCapsule(local + float2(0.0, e), halfSize, radius)
             - sdCapsule(local - float2(0.0, e), halfSize, radius);
    float conf = length(float2(gx, gy)) / (2.0 * e);
    float axisFade = smoothstep(0.15, 0.8, conf);

    float bend = rim * rim * axisFade;
    float edgeGuard = smoothstep(0.0, max(12.0, reflW * 0.18), -d);
    float reflMask = edgeBand * edgeBand * axisFade;
    float bendGate = glowStrength <= 0.0 ? 0.0 : 1.0;

    float iLens = 11.14 * density;
    float2 reflDisp = n2 * reflMask * (iLens * 3.0 * 0.35) * edgeGuard * bendGate;
    float2 disp = n2 * bend * iLens * edgeGuard * bendGate;
    float2 uv = clamp(position - disp - reflDisp, float2(0.0), resolution - 1.0);

    half3 refracted = backdrop.eval(uv).rgb;
    half3 baseSample = backdrop.eval(clamp(position, float2(0.0), resolution - 1.0)).rgb;
    half3 transmitted = mix(baseSample, refracted, bend);
    half lum = dot(transmitted, half3(0.2126, 0.7152, 0.0722));
    half3 vib = clamp(mix(half3(lum), transmitted, mix(1.38, 1.22, half(lightMode))), 0.0, 1.0);

    float diagSpec = 0.28 + 0.72 * max(
        pow(max(rimTL, 0.0001), 1.35),
        pow(max(rimBR, 0.0001), 1.8) * 0.85
    );

    if (lightMode > 0.5) {
        half3 lumaSat = mix(half3(lum), transmitted, 2.05);
        half3 appleLight = clamp(lumaSat * 0.45 + half3(0.50), 0.0, 1.0);
        half3 surfaceL = mix(vib, appleLight, clamp(tintMix, 0.0, 1.0));
        float vertW = clamp(abs(n2.y) * 1.15 - 0.15, 0.0, 1.0);
        float specBand = exp(-depthDp * 0.75) * (0.35 + 0.65 * vertW);
        float topGlowL = exp(-depthDp * 0.22) * max(-n2.y, 0.0) * 0.08 * glowStrength;
        float sideW = 0.45 + 0.55 * abs(n2.x);
        float oDist = (depthDp - 0.55) / 0.55;
        float outlineL = exp(-(oDist * oDist)) * 0.17 * sideW;
        float hDistL = depthDp / 0.75;
        float hairL = exp(-(hDistL * hDistL)) * (0.35 + 0.65 * diagSpec) * 0.24 * edgeLight;
        half3 lightCol = surfaceL
            + half3(specBand * 0.14 * (0.6 + 0.4 * glowStrength) + topGlowL + hairL)
            - half3(outlineL);
        return half4(clamp(lightCol, 0.0, 1.0) * coverage, coverage);
    }

    half3 surface = mix(vib, half3(0.094, 0.094, 0.11), tintMix);
    float innerGlow = exp(-depthDp * 0.19) * (0.28 + 0.72 * max(-n2.y, rimBR * 0.65));
    half3 color = surface + vib * innerGlow * (0.14 + 0.20 * glowStrength);

    float topLip = max(-n2.y, 0.0) * exp(-depthDp * 0.13);
    float botShade = max(n2.y, 0.0) * exp(-depthDp * 0.22);
    color += half3(0.08) * topLip * glowStrength;
    color -= half3(0.04) * botShade;

    float sheenRim = exp(-0.08 * depthDp - 0.24 * depthDp * depthDp);
    float hDist = depthDp / 0.85;
    float hairRim = exp(-(hDist * hDist));
    color += mix(half3(1.0), vib, 0.20) * sheenRim * diagSpec * 0.30 * edgeLight;
    color += half3(1.0) * hairRim * diagSpec * (0.22 + 0.26 * edgeLight);
    return half4(clamp(color, 0.0, 1.0) * coverage, coverage);
}
"""
