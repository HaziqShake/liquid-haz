// SPDX-License-Identifier: GPL-3.0
//
// Hardware liquid-glass view for Android API 33+ (AGSL RuntimeShader).
// Uses a shared half-resolution strip backdrop (SharedBackdrop) recorded
// into a hardware RenderNode so RenderEffect.createRuntimeShaderEffect
// bends real backdrop pixels (blur first, material shader second).
//
// Optical displacement model adapted from react-native-liquid-glassmorphism
// and Anivio GlassBarShader.kt (GPL-3.0); tuned for crisp iOS 26 Liquid Glass
// optics with Cauchy chromatic aberration across the beveled refraction bands,
// interior color vibrancy, continuous hairline Fresnel rim with prismatic
// diffraction, dual-corner specular lips, and ambient scene caustic bounce.

package expo.modules.liquidglassrefraction

import android.annotation.SuppressLint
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
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import expo.modules.kotlin.AppContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

internal object GlassDebugState {
  @Volatile var bitmapSize = "—"
  @Volatile var barBitmapSize = "—"
  @Volatile var navbarFound = false
  @Volatile var navbarHidden = false
  @Volatile var effectDrawnBar = false
  @Volatile var effectDrawnDroplet = false
  @Volatile var lastHash = "—"
  @Volatile var lastRect = "—"
  @Volatile var lastMode = "—"
  @Volatile var dropletFrameFound = false
  @Volatile var barSynthetic = false
  @Volatile var heldAnim = "—"
  @Volatile var srcRectBar = "—"
  @Volatile var srcRectDroplet = "—"

  fun snapshot(): String {
    val nav = if (navbarFound) "Y" else "N"
    val hid = if (navbarHidden) "Y" else "N"
    val bar = if (effectDrawnBar) "Y" else "N"
    val drop = if (effectDrawnDroplet) "Y" else "N"
    val frame = if (dropletFrameFound) "Y" else "N"
    val synth = if (barSynthetic) "Y" else "N"
    return "cap $bitmapSize barcap $barBitmapSize | nav $nav hid $hid | drawn bar $bar drop $drop ($lastMode)\n" +
      "hash $lastHash | rect $lastRect\n" +
      "dropFrame $frame synth $synth | heldAnim $heldAnim | srcBar $srcRectBar srcDrop $srcRectDroplet"
  }
}

@SuppressLint("ViewConstructor")
class GlassView(context: Context, appContext: AppContext) : View(context),
  ViewTreeObserver.OnPreDrawListener {

  companion object {
    private const val TAG = "GlassView"
    const val OUTSET_DP = 24f
    const val CAPTURE_SCALE = 1

    const val DEFAULT_MODE = "bar"
    const val DEFAULT_GLOW_STRENGTH = 0.65f
    const val DEFAULT_BEND_SCALE = 1.0f
    const val DEFAULT_TINT_MIX = 0.10f
    val DEFAULT_TINT_COLOR = floatArrayOf(28f / 255f, 28f / 255f, 30f / 255f)
    val DEFAULT_ACCENT_COLOR = floatArrayOf(1f, 1f, 1f)
    const val DEFAULT_MAGNIFICATION = 1.0f
    const val DEFAULT_BLUR_RADIUS_DP = 3.3f
    const val DROPLET_BEND_SCALE = 0.28f
    const val LENS_DP = 14.85f * 0.75f
    const val HOLD_ANIM_MS = 200L
  }

  private var mode: String = DEFAULT_MODE
  private var glowStrength: Float = DEFAULT_GLOW_STRENGTH
  private var bendScale: Float = DEFAULT_BEND_SCALE
  private var tintMix: Float = DEFAULT_TINT_MIX
  private var tintColor: FloatArray = DEFAULT_TINT_COLOR.copyOf()
  private var accentColor: FloatArray = DEFAULT_ACCENT_COLOR.copyOf()
  private var magnification: Float = DEFAULT_MAGNIFICATION
  private var blurRadiusDp: Float = DEFAULT_BLUR_RADIUS_DP

  private var heldTarget = 0f
  private var heldAnim = 0f
  private var heldAnimFrom = 0f
  private var heldAnimStart = 0L

  private var shader: RuntimeShader? = null
  private val effectNode: RenderNode? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RenderNode("GlassView") else null

  // Cached RenderEffect so pure scroll/glide frames don't reallocate shader effects.
  private var cachedEffect: RenderEffect? = null
  private var effectDirty = true
  private var lastEffectW = -1
  private var lastEffectH = -1

  private var shared: SharedBackdrop? = null
  private var lastHash = 0
  private var haveGoodCapture = false
  private var effectDrawnLogged = false
  private var shaderErrorLogged = false
  private val curRect = Rect()
  private val lastRect = Rect()
  private var lastRectValid = false
  private var lastHiddenNavbar: View? = null
  private var lastHiddenSize = ""
  private var navbarMissingLogged = false

  private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val srcRect = Rect()
  private val dstRect = Rect()
  private val hashRect = Rect()
  private val scratchRect = Rect()

  init {
    setWillNotDraw(false)
    setBackgroundColor(Color.TRANSPARENT)
  }

  fun setMode(value: String) {
    val next = if (value == "droplet") "droplet" else "bar"
    if (mode == next) return
    mode = next
    shader = null
    cachedEffect = null
    effectDirty = true
    effectDrawnLogged = false
    invalidate()
  }

  fun setGlowStrength(value: Float) {
    if (glowStrength == value) return
    glowStrength = value
    effectDirty = true
    invalidate()
  }

  fun setBendScale(value: Float) {
    if (bendScale == value) return
    bendScale = value
    effectDirty = true
    invalidate()
  }

  fun setTintMix(value: Float) {
    if (tintMix == value) return
    tintMix = value
    effectDirty = true
    invalidate()
  }

  fun setTintColor(r: Float, g: Float, b: Float) {
    if (tintColor[0] == r && tintColor[1] == g && tintColor[2] == b) return
    tintColor[0] = r
    tintColor[1] = g
    tintColor[2] = b
    effectDirty = true
    invalidate()
  }

  fun setAccentColor(r: Float, g: Float, b: Float) {
    if (accentColor[0] == r && accentColor[1] == g && accentColor[2] == b) return
    accentColor[0] = r
    accentColor[1] = g
    accentColor[2] = b
    effectDirty = true
    invalidate()
  }

  fun setMagnification(value: Float) {
    if (magnification == value) return
    magnification = value
    effectDirty = true
    invalidate()
  }

  fun setBlurRadius(valueDp: Float) {
    if (blurRadiusDp == valueDp) return
    blurRadiusDp = valueDp
    effectDirty = true
    invalidate()
  }

  fun setHeld(value: Boolean) {
    val target = if (value) 1f else 0f
    if (heldTarget == target) return
    heldTarget = target
    heldAnimFrom = heldAnim
    heldAnimStart = SystemClock.uptimeMillis()
    postInvalidateOnAnimation()
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    viewTreeObserver.addOnPreDrawListener(this)
    val root = rootView
    if (root != null && shared == null) {
      shared = SharedBackdrop.acquire(root, CAPTURE_SCALE)
    }
  }

  override fun onDetachedFromWindow() {
    val observer = viewTreeObserver
    if (observer.isAlive) observer.removeOnPreDrawListener(this)
    shared?.removeRect(this)
    SharedBackdrop.release(rootView, shared)
    shared = null
    cachedEffect = null
    effectDirty = true
    haveGoodCapture = false
    super.onDetachedFromWindow()
  }

  override fun onPreDraw(): Boolean {
    if (SharedBackdrop.capturing || width <= 0 || height <= 0 || !isShown) return true
    val root = rootView ?: return true
    val cap = shared ?: return true

    if (viewRectInRoot(curRect)) {
      if (mode == "droplet") {
        // Expand strip rect to match the enlarged/stretched lifted lens.
        visualRectInRoot(scratchRect)
        cap.updateRect(this, scratchRect)
      } else {
        cap.updateRect(this, curRect)
        val outsetPx = (OUTSET_DP * resources.displayMetrics.density).roundToInt()
        val insetL = curRect.left + outsetPx
        val insetT = curRect.top + outsetPx
        val insetR = curRect.right - outsetPx
        val insetB = curRect.bottom - outsetPx
        if (insetR > insetL && insetB > insetT) {
          scratchRect.set(insetL, insetT, insetR, insetB)
          cap.updateBarSpec(scratchRect, tintColor, tintMix, blurRadiusDp)
        }
      }
    }

    val navbarRoot = findNavbarRoot(root)
    if (navbarRoot != null) {
      val size = "${navbarRoot.width}x${navbarRoot.height}"
      if (navbarRoot !== lastHiddenNavbar || size != lastHiddenSize) {
        lastHiddenNavbar = navbarRoot
        lastHiddenSize = size
      }
    } else if (!navbarMissingLogged) {
      navbarMissingLogged = true
      Log.w(TAG, "capture: navbar root NOT FOUND")
    }

    val wasVisible = navbarRoot?.visibility
    var navbarHiddenThisCapture = false
    val failure = try {
      if (navbarRoot != null) {
        navbarRoot.visibility = View.INVISIBLE
        navbarHiddenThisCapture = true
      }
      cap.captureIfNeeded(root, root.drawingTime)
    } finally {
      if (navbarRoot != null && wasVisible != null) navbarRoot.visibility = wasVisible
    }
    if (failure != null) {
      Log.w(TAG, "backdrop capture failed (${failure.javaClass.simpleName}); reusing last frame")
    }

    if (mode == "droplet") {
      val barFailure = cap.captureBarStripIfNeeded(root, root.drawingTime)
      if (barFailure != null) {
        Log.w(TAG, "bar strip build failed (${barFailure.javaClass.simpleName}); reusing last frame")
      }
    }

    var rectChanged = false
    val activeBarBmp = if (mode == "droplet") shared?.barBitmap?.takeUnless { it.isRecycled } else null
    val bmp = activeBarBmp ?: shared?.bitmap
    val originY =
      if (activeBarBmp != null) shared?.barBitmapOriginY()
      else shared?.bitmapOriginY()
    if (bmp != null && viewRectInBitmap(bmp, curRect, originY)) {
      rectChanged = !lastRectValid || curRect != lastRect
      if (rectChanged) {
        lastRect.set(curRect)
        lastRectValid = true
      }
    }

    val hash = backdropHash(bmp, originY ?: 0)

    val bmpNow = shared?.bitmap
    val barBmpNow = shared?.barBitmap
    GlassDebugState.bitmapSize =
      if (bmpNow != null) "${bmpNow.width}x${bmpNow.height}" else "—"
    GlassDebugState.barBitmapSize =
      if (barBmpNow != null) "${barBmpNow.width}x${barBmpNow.height}" else "—"
    GlassDebugState.barSynthetic = SharedBackdrop.lastBarCaptureSynthetic
    GlassDebugState.navbarFound = navbarRoot != null
    GlassDebugState.navbarHidden = navbarHiddenThisCapture
    GlassDebugState.lastHash = "%08x".format(hash)
    GlassDebugState.lastRect =
      "${curRect.left},${curRect.top},${curRect.right},${curRect.bottom}"
    GlassDebugState.lastMode = mode

    if (!haveGoodCapture || hash != lastHash || rectChanged) {
      lastHash = hash
      haveGoodCapture = true
      postInvalidateOnAnimation()
    }
    return true
  }

  private fun findNavbarRoot(root: View): View? {
    var child: View = this
    var node = parent as? View
    while (node != null && node != root) {
      if (node is ViewGroup && node.childCount > 1 &&
        node.width >= root.width / 2 && node.height >= root.height / 2
      ) {
        return child
      }
      child = node
      node = node.parent as? View
    }
    return null
  }

  private fun backdropHash(): Int =
    backdropHash(shared?.bitmap, shared?.bitmapOriginY() ?: 0)

  private fun backdropHash(bmp: Bitmap?, originY: Int): Int {
    if (bmp == null || bmp.isRecycled) return 0
    if (!viewRectInBitmap(bmp, hashRect, originY)) return 0
    var hash = 1
    val cols = 6
    val rows = 5
    for (r in 0 until rows) {
      val y = hashRect.top + (hashRect.height() - 1) * r / (rows - 1)
      for (c in 0 until cols) {
        val x = hashRect.left + (hashRect.width() - 1) * c / (cols - 1)
        hash = hash * 31 + bmp.getPixel(
          x.coerceIn(0, bmp.width - 1),
          y.coerceIn(0, bmp.height - 1),
        )
      }
    }
    return hash
  }

  private fun viewRectInRoot(out: Rect): Boolean =
    layoutRectInRootFrom(this, out)

  // Computes scale-free layout coordinates in root pixels (used for stable barRectPx).
  private fun layoutRectInRootFrom(start: View, out: Rect): Boolean {
    val root = rootView ?: return false
    var x = 0f
    var y = 0f
    var node: View? = start
    while (node != null && node !== root) {
      val parent = node.parent as? View ?: return false
      x += node.left + node.translationX - parent.scrollX
      y += node.top + node.translationY - parent.scrollY
      node = parent
    }
    if (node !== root) return false
    out.set(
      x.roundToInt(),
      y.roundToInt(),
      (x + start.width).roundToInt(),
      (y + start.height).roundToInt(),
    )
    return true
  }

  // Computes true screen-space bounding box including ancestor scaleX/scaleY
  // (lift expansion, drag squash/stretch, and bar press scale) so the droplet
  // samples 1:1 aligned background + navbar pill pixels with zero stretching.
  private fun visualRectInRoot(out: Rect): Boolean {
    val root = rootView ?: return false
    if (width <= 0 || height <= 0) return false
    var cx = width * 0.5f
    var cy = height * 0.5f
    var totalSx = 1f
    var totalSy = 1f
    var node: View? = this
    while (node != null && node !== root) {
      val parent = node.parent as? View ?: return false
      cx = node.left + node.translationX + node.pivotX + (cx - node.pivotX) * node.scaleX - parent.scrollX
      cy = node.top + node.translationY + node.pivotY + (cy - node.pivotY) * node.scaleY - parent.scrollY
      totalSx *= node.scaleX
      totalSy *= node.scaleY
      node = parent
    }
    if (node !== root) return false
    val halfW = width * 0.5f * abs(totalSx)
    val halfH = height * 0.5f * abs(totalSy)
    out.set(
      (cx - halfW).roundToInt(),
      (cy - halfH).roundToInt(),
      (cx + halfW).roundToInt(),
      (cy + halfH).roundToInt(),
    )
    return out.width() > 0 && out.height() > 0
  }

  private fun viewRectInBitmap(bmp: Bitmap, out: Rect, originY: Int? = null): Boolean {
    val origin = originY ?: (shared?.bitmapOriginY() ?: 0)
    val ok = if (mode == "droplet") visualRectInRoot(scratchRect) else layoutRectInRootFrom(this, scratchRect)
    if (!ok) return false
    val left = scratchRect.left / CAPTURE_SCALE
    val top = (scratchRect.top - origin) / CAPTURE_SCALE
    val right = scratchRect.right / CAPTURE_SCALE
    val bottom = (scratchRect.bottom - origin) / CAPTURE_SCALE
    if (right <= 0 || bottom <= 0 || left >= bmp.width || top >= bmp.height) return false
    out.set(
      left.coerceIn(0, bmp.width),
      top.coerceIn(0, bmp.height),
      right.coerceIn(0, bmp.width),
      bottom.coerceIn(0, bmp.height),
    )
    return out.width() > 0 && out.height() > 0
  }

  // Draws the exact screen-aligned sub-rect of bmp into canvas proportionally,
  // preventing stretching if OUTSET extends past the bottom edge of the screen.
  private fun drawMappedBackdrop(
    canvas: Canvas,
    bmp: Bitmap,
    originY: Int,
    dstW: Int,
    dstH: Int,
  ): Boolean {
    val ok = if (mode == "droplet") visualRectInRoot(scratchRect) else layoutRectInRootFrom(this, scratchRect)
    if (!ok) return false
    val rawL = scratchRect.left.toFloat() / CAPTURE_SCALE
    val rawT = (scratchRect.top - originY).toFloat() / CAPTURE_SCALE
    val rawR = scratchRect.right.toFloat() / CAPTURE_SCALE
    val rawB = (scratchRect.bottom - originY).toFloat() / CAPTURE_SCALE
    val rawW = rawR - rawL
    val rawH = rawB - rawT
    if (rawW <= 0f || rawH <= 0f) return false

    val clL = rawL.coerceIn(0f, bmp.width.toFloat())
    val clT = rawT.coerceIn(0f, bmp.height.toFloat())
    val clR = rawR.coerceIn(0f, bmp.width.toFloat())
    val clB = rawB.coerceIn(0f, bmp.height.toFloat())
    if (clR <= clL || clB <= clT) return false

    srcRect.set(
      clL.toInt().coerceIn(0, bmp.width),
      clT.toInt().coerceIn(0, bmp.height),
      ceil(clR).toInt().coerceIn(0, bmp.width),
      ceil(clB).toInt().coerceIn(0, bmp.height),
    )
    if (srcRect.width() <= 0 || srcRect.height() <= 0) return false
    dstRect.set(
      ((clL - rawL) * dstW / rawW).roundToInt(),
      ((clT - rawT) * dstH / rawH).roundToInt(),
      ((clR - rawL) * dstW / rawW).roundToInt(),
      ((clB - rawT) * dstH / rawH).roundToInt(),
    )
    canvas.drawBitmap(bmp, srcRect, dstRect, null)
    return true
  }

  override fun draw(canvas: Canvas) {
    if (SharedBackdrop.capturing) return
    super.draw(canvas)
  }

  override fun onDraw(canvas: Canvas) {
    val w = width
    val h = height
    if (w <= 0 || h <= 0 || !canvas.isHardwareAccelerated) return

    if (heldAnim != heldTarget) {
      val now = SystemClock.uptimeMillis()
      val t = ((now - heldAnimStart).toFloat() / HOLD_ANIM_MS).coerceIn(0f, 1f)
      val eased = 1f - (1f - t) * (1f - t) * (1f - t)
      heldAnim = heldAnimFrom + (heldTarget - heldAnimFrom) * eased
      effectDirty = true
      if (t < 1f) {
        postInvalidateOnAnimation()
      } else {
        heldAnim = heldTarget
      }
    }

    val activeBarBmp = if (mode == "droplet") shared?.barBitmap?.takeUnless { it.isRecycled } else null
    val bmp = activeBarBmp ?: shared?.bitmap
    val originY = (if (activeBarBmp != null) shared?.barBitmapOriginY() else shared?.bitmapOriginY()) ?: 0
    val node = effectNode
    val activeShader = shaderForMode()
    if (bmp != null && !bmp.isRecycled && node != null && activeShader != null) {
      node.setPosition(0, 0, w, h)
      val rec = node.beginRecording()
      if (!drawMappedBackdrop(rec, bmp, originY, w, h)) {
        srcRect.set(0, 0, bmp.width, bmp.height)
        dstRect.set(0, 0, w, h)
        rec.drawBitmap(bmp, srcRect, dstRect, null)
      }
      val rectText = "${srcRect.left},${srcRect.top},${srcRect.right},${srcRect.bottom}"
      if (mode == "droplet") {
        GlassDebugState.srcRectDroplet = rectText
        GlassDebugState.effectDrawnDroplet = true
      } else {
        GlassDebugState.srcRectBar = rectText
        GlassDebugState.effectDrawnBar = true
      }
      GlassDebugState.heldAnim = "%.2f".format(heldAnim)
      GlassDebugState.lastMode = mode
      node.endRecording()

      if (effectDirty || cachedEffect == null || w != lastEffectW || h != lastEffectH) {
        cachedEffect = buildEffect(activeShader, w, h)
        node.setRenderEffect(cachedEffect)
        effectDirty = false
        lastEffectW = w
        lastEffectH = h
      }

      canvas.drawRenderNode(node)
      if (!effectDrawnLogged) {
        effectDrawnLogged = true
        Log.d(TAG, "GlassView: EFFECT DRAWN mode=$mode size=${w}x$h")
      }
      return
    }

    if (mode == "bar") {
      fallbackPaint.color = Color.argb(
        90,
        (tintColor[0] * 255).toInt().coerceIn(0, 255),
        (tintColor[1] * 255).toInt().coerceIn(0, 255),
        (tintColor[2] * 255).toInt().coerceIn(0, 255),
      )
      val radius = h / 2f
      canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius, fallbackPaint)
    }
  }

  private fun shaderForMode(): RuntimeShader? {
    shader?.let { return it }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return try {
      RuntimeShader(GLASS_SHADER_SOURCE).also {
        shader = it
        effectDirty = true
      }
    } catch (t: Throwable) {
      if (!shaderErrorLogged) {
        shaderErrorLogged = true
        Log.w(TAG, "AGSL shader failed to compile (${t.javaClass.simpleName}); using tint fallback", t)
      }
      null
    }
  }

  private fun buildEffect(shader: RuntimeShader, w: Int, h: Int): RenderEffect? {
    val density = resources.displayMetrics.density
    val isDroplet = mode == "droplet"
    val mag = if (isDroplet) 1f + (magnification - 1f) * heldAnim else 1f

    shader.setFloatUniform("resolution", w.toFloat(), h.toFloat())
    shader.setFloatUniform("density", density)
    shader.setFloatUniform("outset", OUTSET_DP * density)
    shader.setFloatUniform("glowStrength", glowStrength)
    shader.setFloatUniform("bendScale", if (isDroplet) DROPLET_BEND_SCALE else bendScale)
    shader.setFloatUniform("tintMix", tintMix)
    shader.setFloatUniform("tintColor", tintColor[0], tintColor[1], tintColor[2])
    shader.setFloatUniform("accentColor", accentColor[0], accentColor[1], accentColor[2])
    shader.setFloatUniform("iLens", LENS_DP * density)
    shader.setFloatUniform("magnification", mag)
    shader.setFloatUniform("isDroplet", if (isDroplet) 1f else 0f)
    shader.setFloatUniform("heldAmt", if (isDroplet) heldAnim else 0f)

    return try {
      val material = RenderEffect.createRuntimeShaderEffect(shader, "backdrop")
      val blurDp = if (isDroplet) 0f else blurRadiusDp
      val blurPx = (blurDp * density).coerceAtLeast(0f)
      if (blurPx <= 0f) return material
      val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
      RenderEffect.createChainEffect(material, blur)
    } catch (t: Throwable) {
      Log.w(TAG, "RenderEffect failed (${t.javaClass.simpleName}); drawing un-blurred", t)
      null
    }
  }
}

private const val GLASS_SHADER_SOURCE = """
uniform shader backdrop;
uniform float2 resolution;
uniform float density;
uniform float outset;
uniform float glowStrength;
uniform float bendScale;
uniform float tintMix;
uniform half3 tintColor;
uniform half3 accentColor;
uniform float iLens;
uniform float magnification;
uniform float isDroplet;
uniform float heldAmt;

float sdCapsule(float2 p, float2 halfSize, float radius) {
    float2 q = float2(max(abs(p.x) - halfSize.x + radius, 0.0), p.y);
    return length(q) - radius;
}

half4 main(float2 position) {
    float2 b = resolution * 0.5;
    float2 local = position - b;
    float2 halfSize = b - outset;
    float radius = halfSize.y;
    float d = sdCapsule(local, halfSize, radius);
    float coverage = 1.0 - smoothstep(-0.5, 0.5, d);

    // Analytic outward capsule normal.
    float2 capQ = float2(max(abs(local.x) - halfSize.x + radius, 0.0), local.y);
    float distC = length(capQ);
    float2 n2 = float2(capQ.x * sign(local.x), capQ.y) / max(distC, 0.001);

    // Detect dark vs light mode from tintColor luminance.
    half tintLum = dot(tintColor, half3(0.2126, 0.7152, 0.0722));
    half lightMode = clamp((tintLum - 0.3) * 2.5, 0.0, 1.0);

    // Droplet (lifted/held iOS 27 _UILiquidLensView): exact GlassLensBlend
    // optics — circular-bevel outward displacement (h=11.2dp, max 30dp), outer
    // lower soft shadow in the OUTSET band, adaptive legibility floor (prevents
    // white-on-white in dark mode and black-on-black in light mode), rounded-end
    // shade (0.05 across 8dp), 0.5dp dark inner ring (0.30), vertical-biased
    // rim highlight (22/255 + 40/255*|ny|), and subtle interior brightening.
    if (isDroplet > 0.5) {
        float depthDp = max(-d, 0.0) / max(density, 0.5);
        float outDp = max(d, 0.0) / max(density, 0.5);
        if (d >= 0.0) {
            // Soft outer shadow below the lifted lens (peaks 4dp outside rim).
            if (n2.y > 0.0 && outDp < 12.0 && heldAmt > 0.01) {
                float tSh = (outDp - 4.0) / 4.0;
                float shA = 0.11 * n2.y * exp(-(tSh * tSh)) * heldAmt;
                return half4(0.0, 0.0, 0.0, shA);
            }
            return half4(0.0);
        }

        // Exact circular-bevel outward displacement (h = 11.2dp, cap = 30dp).
        float bevelH = 11.2;
        float bevelShift = 0.0;
        if (depthDp < bevelH) {
            float tb = (bevelH - depthDp) / bevelH;
            bevelShift = min((bevelH - depthDp) / sqrt(max(0.002, 1.0 - tb * tb)), 30.0);
        }
        float bendGateD = glowStrength <= 0.0 ? 0.0 : 1.0;
        float2 dropDisp = n2 * (bevelShift * density * 0.26 * bendGateD);
        // Cauchy chromatic aberration along the lens bevel (R bends least, B most; 0 at center).
        float2 dropCa = dropDisp * (0.14 * clamp(glowStrength, 0.0, 1.5));
        float2 dUvR = clamp(position + dropDisp - dropCa, float2(0.0), resolution - 1.0);
        float2 dUvG = clamp(position + dropDisp,          float2(0.0), resolution - 1.0);
        float2 dUvB = clamp(position + dropDisp + dropCa, float2(0.0), resolution - 1.0);
        half3 dropTr = half3(
            backdrop.eval(dUvR).r,
            backdrop.eval(dUvG).g,
            backdrop.eval(dUvB).b
        );
        half dropLum = dot(dropTr, half3(0.2126, 0.7152, 0.0722));
        half3 dropVib = clamp(mix(half3(dropLum), dropTr, 1.18), 0.0, 1.0);

        // Soft adaptive contrast floor (barBitmap already carries the pill frost inside the bar).
        half3 darkBase = mix(dropVib, tintColor, 0.12);
        half3 lightBase = mix(dropVib, half3(1.0), 0.18);
        half3 dropSurf = mix(darkBase, lightBase, lightMode);

        // Rounded-end shade: END_SHADE = 0.05 across 8dp weighted by |n2.x|.
        float endBand = 1.0 - smoothstep(5.6, 8.0, depthDp);
        float endShade = 1.0 - 0.05 * abs(n2.x) * endBand;

        // Interior brightening (+10/255 dark, +4/255 light).
        half brightLift = mix(10.0 / 255.0, 4.0 / 255.0, lightMode);
        half3 dropCol = dropSurf * endShade + half3(brightLift);

        // Vertical-biased inner rim highlight with subtle prismatic diffraction.
        float pastRing = depthDp - 0.5;
        if (pastRing >= 0.0) {
            float rimLight = ((22.0 / 255.0) + (40.0 / 255.0) * abs(n2.y)) * exp(-pastRing / 0.6);
            half3 rimCa = half3(
                1.0 + 0.16 * n2.x * glowStrength,
                1.0,
                1.0 - 0.16 * n2.x * glowStrength
            );
            dropCol += rimCa * rimLight;
        }

        // Crisp dark inner outline ring (OUTLINE = 0.30, 0.5dp wide).
        float ringHalf = 0.65;
        float ring = 1.0 - abs(depthDp - ringHalf) / ringHalf;
        if (ring > 0.0) {
            dropCol *= 1.0 - 0.30 * min(ring, 1.0);
        }

        return half4(clamp(dropCol, 0.0, 1.0) * coverage, coverage);
    }

    if (coverage <= 0.0) return half4(0.0);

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

    float2 reflDisp = n2 * reflMask * (iLens * 3.0 * 0.35) * edgeGuard * bendScale * bendGate;
    float2 disp = n2 * bend * iLens * edgeGuard * bendScale * bendGate;

    float2 magBase = magnification == 1.0 ? position : b + (position - b) / magnification;
    float2 clampedBase = clamp(magBase, float2(0.0), resolution - 1.0);
    float2 totalDisp = disp + reflDisp;

    // Optical chromatic aberration across the navbar pill rim refraction & diffraction band.
    float2 caShift = totalDisp * (0.18 * clamp(glowStrength, 0.0, 1.5));
    float2 uvR = clamp(magBase - totalDisp + caShift, float2(0.0), resolution - 1.0);
    float2 uvG = clamp(magBase - totalDisp,           float2(0.0), resolution - 1.0);
    float2 uvB = clamp(magBase - totalDisp - caShift, float2(0.0), resolution - 1.0);

    half3 refracted = half3(
        backdrop.eval(uvR).r,
        backdrop.eval(uvG).g,
        backdrop.eval(uvB).b
    );
    half3 baseSample = backdrop.eval(clampedBase).rgb;

    float depth = max(-d, 0.0) / max(density, 0.5);
    float2 tlDir = float2(-0.7508, -0.6605);
    float2 brDir = float2(0.7508, 0.6605);
    float rimTL = clamp(dot(n2, tlDir), 0.0, 1.0);
    float rimBR = clamp(dot(n2, brDir), 0.0, 1.0);

    // Outer bar: frosted-clear iOS 26/27 Liquid Glass with vibrancy, continuous
    // hairline Fresnel rim with prismatic diffraction, dual-corner specular lips,
    // and subtle scene caustic.
    half3 transmitted = mix(baseSample, refracted, bend);
    half lum = dot(transmitted, half3(0.2126, 0.7152, 0.0722));
    half satBoost = mix(1.38, 1.22, lightMode);
    half3 vib = clamp(mix(half3(lum), transmitted, satBoost), 0.0, 1.0);

    float diagSpec = 0.28 + 0.72 * max(
        pow(max(rimTL, 0.0001), 1.35),
        pow(max(rimBR, 0.0001), 1.8) * 0.85
    );

    // Light mode: measured iOS 27 floating-pill affine material (liquidPill27):
    // keeps backdrop chroma alive (sat*scale ~ 0.92) while lifting luminance
    // cleanly without milky white blowout, plus subtle top/bottom specular band
    // and crisp dark boundary outline so it separates on pure white pages too.
    if (lightMode > 0.5) {
        half3 lumaSat = mix(half3(lum), transmitted, 2.05);
        half3 appleLight = clamp(lumaSat * 0.45 + half3(0.50), 0.0, 1.0);
        half3 surfaceL = mix(vib, appleLight, clamp(tintMix, 0.0, 1.0));
        float vertW = clamp(abs(n2.y) * 1.15 - 0.15, 0.0, 1.0);
        float specBand = exp(-depth * 0.75) * (0.35 + 0.65 * vertW);
        float topGlowL = exp(-depth * 0.22) * max(-n2.y, 0.0) * 0.08 * glowStrength;
        float sideW = 0.45 + 0.55 * abs(n2.x);
        float oDist = (depth - 0.55) / 0.55;
        float outlineL = exp(-(oDist * oDist)) * 0.17 * sideW;
        float hDistL = depth / 0.75;
        float hairL = exp(-(hDistL * hDistL)) * (0.35 + 0.65 * diagSpec) * 0.24;
        half3 diffL = half3(
            1.0 + 0.20 * n2.x * glowStrength,
            1.0,
            1.0 - 0.20 * n2.x * glowStrength
        );
        half3 lightCol = surfaceL
            + half3(specBand * 0.14 * (0.6 + 0.4 * glowStrength) + topGlowL)
            + diffL * hairL
            - half3(outlineL);
        return half4(clamp(lightCol, 0.0, 1.0) * coverage, coverage);
    }

    half3 surface = mix(vib, tintColor, tintMix);

    float innerGlow = exp(-depth * 0.19) * (0.28 + 0.72 * max(-n2.y, rimBR * 0.65));
    half3 causticTint = mix(vib, accentColor, 0.16);
    half3 color = surface + causticTint * innerGlow * (0.14 + 0.20 * glowStrength);

    float topLip = max(-n2.y, 0.0) * exp(-depth * 0.13);
    float botShade = max(n2.y, 0.0) * exp(-depth * 0.22);
    color += half3(0.08) * topLip * glowStrength;
    color -= half3(0.04) * botShade;

    float sheenRim = exp(-0.08 * depth - 0.24 * depth * depth);
    float hDist = depth / 0.85;
    float hairRim = exp(-(hDist * hDist));
    half3 rimTint = mix(half3(1.0), mix(vib, accentColor, 0.20), 0.25);
    half3 diffD = half3(
        1.0 + 0.24 * n2.x * glowStrength,
        1.0,
        1.0 - 0.24 * n2.x * glowStrength
    );
    color += rimTint * sheenRim * diagSpec * 0.30 * glowStrength;
    color += diffD * hairRim * diagSpec * (0.22 + 0.26 * glowStrength);

    return half4(clamp(color, 0.0, 1.0) * coverage, coverage);
}
"""
