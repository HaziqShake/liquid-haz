// SPDX-License-Identifier: GPL-3.0
//
// One shared backdrop capture per root view, used by every GlassView
// under that root.
//
// WHY THIS EXISTS. Android's RenderEffect.createRuntimeShaderEffect()
// feeds a shader the contents of the RenderNode the effect sits on —
// never the pixels behind the view. An empty view with a RenderEffect
// therefore refracts nothing: its shader input is transparent. That
// is exactly why builds 1-3 showed blur but no refraction at all.
// The only way a glass view can bend the live backdrop is to be GIVEN
// the backdrop as pixels: draw the root hierarchy once into a bitmap,
// then hand each glass view the sub-rectangle it sits over.
//
// COST, AND WHY IT IS CHEAP ENOUGH. The capture is the single most
// expensive thing this module does, so it is shared and throttled:
//  - ONE bitmap per root, not one per glass view. The bar and the
//    droplet read the same bitmap and differ only in which rectangle
//    they sample.
//  - HALF RESOLUTION (scale 2). A 1080x2400 root becomes a 540x1200
//    ARGB_8888 bitmap (~2.6 MB). Half resolution also pre-softens the
//    backdrop, which is what glass wants anyway.
//  - ONCE PER FRAME, at most. captureIfNeeded() is keyed on the root's
//    drawingTime, which is identical for every view drawn in the same
//    frame: the first glass view to reach onPreDraw captures, the rest
//    no-op.
//  - The bitmap is freed when the last glass view under the root
//    unmounts, never left alive for a screen nobody is on.
// The per-view dirty check (a cheap sampled hash) lives in GlassView:
// on a static screen the hash settles and capture + repaint stop
// entirely, so a static screen costs zero capture work.
//
// BUILD 11 — STRIP CAPTURE. The full-root capture was the biggest
// lag source: every frame it software-drew the WHOLE screen
// (~800dp tall) to feed two glass views that together cover ~110dp
// at the bottom. Now the bitmap holds only the STRIP behind the
// glass: the union of the glass views' rectangles (each view
// registers its rect in root pixels via updateRect() on every
// onPreDraw), expanded by STRIP_MARGIN_DP above and below. The
// margin is the refraction's mirror-band reach (iLens * 3 * 0.35
// = ~11.6dp) plus the chain blur radius (3.3dp at the build 10
// default), rounded up to 16dp — the shader can only sample inside
// its own node (samples outside clamp), and the node already spans
// the pill + 24dp outset, so 16dp beyond the view rects is margin
// on top of margin; it exists so a one-frame rect lag (a view that
// moved after the strip was computed) can never leave a glass view
// sampling outside the bitmap. The strip is FULL WIDTH (the bar is
// 90% of the width, so a horizontal crop would save almost nothing
// and would add an x-origin to every mapping) and ~145dp tall
// instead of ~800dp: ~80% fewer pixels drawn and stored per
// capture. The bitmap origin is the strip's top edge in root
// pixels; GlassView subtracts it (bitmapOriginY) when mapping its
// rect into the bitmap, so the bend lands exactly as before — the
// shader still sees the same pixels at the same relative offsets,
// only the bitmap is shorter. The debug readout's `cap` size now
// reads the strip size (e.g. 540x72), which is itself the proof
// the strip capture is live on device.
//
// BUILD 13 — SECOND STRIP (bar-included). The droplet samples a
// background-only bitmap, so on hold it could only ever show the
// photo and the re-rendered icon — never the bar. A second strip
// bitmap is built with the background photo + a synthetic pill
// surface (see BUILD 14); the droplet samples it ALWAYS now
// (barMix 1). Captured whenever the droplet is shown; at rest it
// is no longer skipped. Both bitmaps are strips with the same
// origin, so the mapping is unchanged.
// BUILD 14 — SYNTHETIC PILL SURFACE. The build 13 strip CANNOT
// contain the bar's live glass by construction (GlassView.draw()
// short-circuits during any capture, and a hardware RenderNode
// cannot draw into the software capture canvas), so the captured
// bar image carried the edge light, icons and labels over the
// UNBENT photo — and three builds in a row the sim called that
// "the navbar visible" while Haziq's phone disagreed. The bar
// bitmap is now BUILT, not just captured: background photo +
// a synthetic pill surface (the photo under the pill region,
// software-blurred to the chain blur radius and tinted at the
// 0.10 mix) + the navbar's non-glass content (icons, labels,
// edge light) drawn over it — DELETED in build 16, see
// captureBarStripSynthetic.
// The droplet's own rim bend + chain blur apply on top, as
// before. If the synthetic path is unavailable the capture falls
// back to the plain build 13 capture and logs it (readout synth
// N), never a silent claim.
// BUILD 16 — NO ICONS IN THE BAR STRIP, EVER. Haziq: stop
// duplicating the icons in the back. The build 14 step 3 (drawing
// the navbar root subtree — icons, labels, edge light — over the
// synthetic pill) is DELETED, and both plain-capture fallbacks
// are neutralised: when there is no usable background strip the
// bar capture is SKIPPED outright (the droplet reuses the last
// bar frame) instead of falling back to a plain capture that
// would put the icons back. The bar bitmap is now photo +
// synthetic pill ONLY — no icons, no labels, no bar edge light
// (the droplet keeps its own DropletEdgeLight above the glass).
// The icons render only in the single front row in TS, above the
// droplet, always. Consequence: the droplet no longer magnifies
// the icons at all; on hold it is a clear enlarged capsule
// (sampled photo scaled 1.4x) sitting behind crisp 1.0x icons.
// HONEST LIMIT: the bar's own live glass (its refraction/blurs)
// cannot be in a software capture — a hardware RenderNode cannot
// draw into the software capture canvas, and every glass view
// skips drawing during any capture — so the pill surface is
// synthetic (blurred photo + tint, no live bend), and the
// droplet's own rim bend + chain blur apply on top.
//
// FEEDBACK LOOP. While a capture is running, `capturing` is true and
// every GlassView short-circuits its draw(), so no glass ever ends up
// inside the backdrop — otherwise the glass would refract itself.

package expo.modules.liquidglassrefraction

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import android.view.View
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal class SharedBackdrop(private val scale: Int) {

  /**
   * BUILD 12 — one strip bitmap and its capture bookkeeping. There
   * are TWO captures now, sharing the same strip (the union of the
   * glass rects + margin):
   *   - bg: the background-only strip (the whole navbar hidden
   *     while capturing). This is the capture every build since 5
   *     has used; the bar and the droplet at rest sample it.
   *   - bar: the bar-included strip. BUILD 14: BUILT, not just
   *     captured — background photo + a synthetic pill surface
   *     (blurred photo + tint under the pill region) (see
   *     captureBarStripSynthetic). BUILD 16: NO icons, labels or
   *     edge light are drawn into it anymore — the bar bitmap is
   *     photo + synthetic pill ONLY. The droplet samples it ALWAYS
   *     now (barMix 1), at rest as well as on hold. Captured
   *     whenever the droplet is shown.
   * Both bitmaps are strips with the same origin, so the
   * bitmapOriginY mapping is the same for both.
   */
  private class StripCapture {
    var bitmap: Bitmap? = null
    var canvas: Canvas? = null
    var capturedFrame = -1L
    var capturedBgFrame = -1L
    var capturedStripTopPx = -1
    var capturedStripHeightPx = -1
    var stripTopPx = 0
  }

  private val bg = StripCapture()
  private val bar = StripCapture()

  // Exact inset bar pill spec published by the `mode="bar"` GlassView.
  private val barRectPx = Rect()
  private var barRectValid = false
  private val barTintRgb = floatArrayOf(24f / 255f, 24f / 255f, 28f / 255f)
  private var barTintMix = 0.10f
  private var barBlurDp = 2.7f
  private var barSpecDirty = true

  fun updateBarSpec(rectPx: Rect, tintRgb: FloatArray, tintMix: Float, blurDp: Float) {
    val changed =
      !barRectValid ||
        barRectPx != rectPx ||
        barTintRgb[0] != tintRgb[0] ||
        barTintRgb[1] != tintRgb[1] ||
        barTintRgb[2] != tintRgb[2] ||
        barTintMix != tintMix ||
        barBlurDp != blurDp
    if (!changed) return
    barRectPx.set(rectPx)
    barRectValid = true
    barTintRgb[0] = tintRgb[0]
    barTintRgb[1] = tintRgb[1]
    barTintRgb[2] = tintRgb[2]
    barTintMix = tintMix
    barBlurDp = blurDp
    barSpecDirty = true
  }

  val bitmap: Bitmap?
    get() = bg.bitmap

  /** The bar-included strip bitmap (droplet only). */
  val barBitmap: Bitmap?
    get() = bar.bitmap

  /** Live glass views under this root. The bitmap dies with the last one. */
  var refCount = 0

  // ---- BUILD 11: strip capture state ----

  /**
   * The glass views' rectangles in ROOT pixels (full resolution),
   * keyed by the view itself. Each GlassView refreshes its entry
   * in onPreDraw, before triggering the capture, so the strip
   * follows a gliding droplet, a shrinking bar and a held droplet
   * that has grown past the bar. Entries are dropped in
   * onDetachedFromWindow via removeRect().
   */
  private val glassRects = mutableMapOf<Any, Rect>()

  /** Bitmap origin in root pixels: the strip's top edge. GlassView
   *  subtracts this when mapping its rect into the bitmap. 0 while
   *  the capture is still full-root (no rects registered yet).
   *  BUILD 12: the bar strip shares the bg strip (same stripFor),
   *  so both origins are the same value; barBitmapOriginY() reads
   *  the bar capture's own record for correctness. */
  fun bitmapOriginY(): Int = bg.stripTopPx

  fun barBitmapOriginY(): Int = bar.stripTopPx

  fun updateRect(key: Any, rect: Rect) {
    val slot = glassRects[key]
    if (slot == null) {
      glassRects[key] = Rect(rect)
    } else {
      slot.set(rect)
    }
  }

  fun removeRect(key: Any) {
    glassRects.remove(key)
  }

  /**
   * The strip to capture, in root pixels: the union of the
   * registered glass rects, expanded by the margin above and below,
   * clamped to the root. Full width. Falls back to the whole root
   * when no rect has been registered yet (first frame), so the
   * capture can never come back empty.
   */
  private fun stripFor(root: View, density: Float): Rect {
    val marginPx = (STRIP_MARGIN_DP * density).toInt()
    if (glassRects.isEmpty()) {
      return Rect(0, 0, root.width, root.height)
    }
    var top = Int.MAX_VALUE
    var bottom = Int.MIN_VALUE
    for (r in glassRects.values) {
      top = min(top, r.top)
      bottom = max(bottom, r.bottom)
    }
    val h = root.height
    return Rect(0, max(0, top - marginPx), root.width, min(h, bottom + marginPx))
  }

  /**
   * Capture the strip, unless this frame's capture already happened
   * for the CURRENT strip. A strip change recaptures inside the same
   * frame (see StripCapture.capturedStripTopPx).
   *
   * The caller hides whatever must stay out of THIS capture before
   * calling and restores it after: the background-only capture hides
   * the whole navbar root; the bar-included capture hides only the
   * droplet subtree. The capture itself just draws the root.
   * @return null on success (or a no-op), or the throwable if a view
   * behind the glass refused a software draw.
   */
  fun captureIfNeeded(root: View, frame: Long): Throwable? {
    return captureStrip(root, frame, bg)
  }

  // BUILD 16: captureBarStripIfNeeded is DELETED. It was the
  // plain build 13 capture (navbar visible, icons drawn into the
  // bar strip) and the fallback for both the synthetic path and
  // the no-bar-rect path in GlassView — every use of it put the
  // back copy of the icons back in. The bar strip is now built
  // ONLY by captureBarStripSynthetic (photo + synthetic pill,
  // no icons); when that cannot run, the bar capture is skipped
  // and the droplet reuses the last bar frame.

  private fun captureStrip(root: View, frame: Long, target: StripCapture): Throwable? {
    val density = root.resources.displayMetrics.density
    val strip = stripFor(root, density)
    if (frame == target.capturedFrame && strip.top == target.capturedStripTopPx &&
      strip.height() == target.capturedStripHeightPx
    ) {
      return null
    }
    val c = stripCanvas(target, strip, root, density) ?: return null
    val bmp = target.bitmap ?: return null

    bmp.eraseColor(Color.TRANSPARENT)
    c.save()
    val s = 1f / scale
    c.scale(s, s)
    // The bitmap starts at the strip's top edge: shift the root up
    // by exactly that, so strip pixels land at bitmap row 0.
    c.translate(0f, -strip.top.toFloat())
    c.clipRect(0f, strip.top.toFloat(), root.width.toFloat(), strip.bottom.toFloat())
    capturing = true
    return try {
      root.draw(c)
      // BUILD 14: mark the frame captured ONLY after a successful
      // draw. The old code marked it BEFORE drawing, so a throwing
      // draw left a transparent bitmap marked done and every view
      // reused a blank frame for the rest of the frame. A throwing
      // draw now leaves the frame unmarked, so the next glass view
      // in the same frame retries it (at most once per view).
      // View.getDrawingTime() is stable across every view drawn in
      // the same frame, which is exactly the "capture once per
      // frame" token we need without hooking Choreographer.
      target.capturedFrame = frame
      target.capturedStripTopPx = strip.top
      target.capturedStripHeightPx = strip.height()
      target.stripTopPx = strip.top
      null
    } catch (t: Throwable) {
      t
    } finally {
      capturing = false
      c.restore()
    }
  }

  /**
   * BUILD 11 — strip-height quantisation: the strip height is
   * quantised UP to 16dp buckets, so a shrink/hold animation that
   * moves the strip height by a few dp a frame does not reallocate
   * the bitmap every frame — the bitmap is recreated only when the
   * bucket changes. The bitmap may be a little taller than the
   * strip; the extra rows are never sampled (every view rect sits
   * inside the strip). Allocate (or reuse) the strip bitmap for
   * `target`, sized for `strip`. Returns the bitmap's canvas, or
   * null when the strip has no size.
   */
  private fun stripCanvas(target: StripCapture, strip: Rect, root: View, density: Float): Canvas? {
    val w = root.width / scale
    val bucketPx = (STRIP_BUCKET_DP * density).toInt().coerceAtLeast(1)
    val stripHPx = (ceil(strip.height().toDouble() / bucketPx) * bucketPx).toInt()
    val h = stripHPx / scale
    if (w <= 0 || h <= 0) return null
    var bmp = target.bitmap
    if (bmp == null || bmp.width != w || bmp.height != h) {
      bmp?.recycle()
      bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      target.bitmap = bmp
      target.canvas = Canvas(bmp)
    }
    return target.canvas
  }

  private val pillPath = Path()
  private val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
  private val tintPaint = Paint().apply { style = Paint.Style.FILL }
  private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
  private val smallSrcRect = Rect()
  private val smallDstRect = RectF()
  private val pillRect = RectF()
  private val drawDstRect = RectF()
  private var smallBmp: Bitmap? = null
  private var smallCanvas: Canvas? = null
  private var blurPixels = IntArray(0)
  private var blurTmp = IntArray(0)

  /**
   * Builds or refreshes the droplet's synthetic bar strip from the latest
   * `mode="bar"` spec registered via [updateBarSpec]. Rebuilds automatically
   * whenever `bg` refreshes, the strip geometry changes, or the bar spec
   * (size, mode, blur, tint) changes.
   */
  fun captureBarStripIfNeeded(root: View, frame: Long): Throwable? {
    if (!barRectValid) return null
    return captureBarStripSynthetic(
      root,
      frame,
      barRectPx,
      barTintRgb,
      barTintMix,
      barBlurDp,
    )
  }

  /**
   * Builds the droplet's synthetic bar strip:
   *   1. the background-only strip copied opaque;
   *   2. a synthetic pill surface (the photo under the pill region,
   *      smoothed with a 3-pass separable Gaussian box blur, tinted to match
   *      dark or light mode, plus a crisp perimeter hairline rim).
   *
   * No icons, labels, or corner speculars are drawn into this bitmap —
   * icons render exclusively in the front layers.
   */
  fun captureBarStripSynthetic(
    root: View,
    frame: Long,
    barRectPx: Rect,
    tintRgb: FloatArray,
    tintMix: Float,
    blurDp: Float,
  ): Throwable? {
    val density = root.resources.displayMetrics.density
    val strip = stripFor(root, density)
    if (
      !barSpecDirty &&
      bg.capturedFrame == bar.capturedBgFrame &&
      strip.top == bar.capturedStripTopPx &&
      strip.height() == bar.capturedStripHeightPx
    ) {
      return null
    }
    val bgBmp = bg.bitmap
    val c = stripCanvas(bar, strip, root, density)
    val barBmp = bar.bitmap
    if (c == null || barBmp == null) {
      lastBarCaptureSynthetic = false
      Log.w(TAG, "bar capture: no bar bitmap, skipping (droplet reuses last bar frame)")
      return null
    }
    if (bgBmp == null || bgBmp.isRecycled) {
      lastBarCaptureSynthetic = false
      Log.w(TAG, "bar capture: no usable bg strip, skipping (droplet reuses last bar frame)")
      return null
    }
    capturing = true
    return try {
      c.drawBitmap(bgBmp, 0f, 0f, null)
      drawSyntheticPill(c, bgBmp, barRectPx, strip.top, tintRgb, tintMix, blurDp, density)
      bar.capturedFrame = frame
      bar.capturedBgFrame = bg.capturedFrame
      bar.capturedStripTopPx = strip.top
      bar.capturedStripHeightPx = strip.height()
      bar.stripTopPx = strip.top
      barSpecDirty = false
      lastBarCaptureSynthetic = true
      null
    } catch (t: Throwable) {
      lastBarCaptureSynthetic = false
      t
    } finally {
      capturing = false
    }
  }

  /**
   * Division-free separable clamp-to-edge box blur pass (src -> dst horizontal,
   * dst -> src vertical) using Q16 fixed-point reciprocal multiplication.
   * Running 3 passes converges closely to a smooth Gaussian with zero blockiness.
   */
  private fun boxBlurPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val r = radius.coerceIn(1, 14)
    val div = 2 * r + 1
    val mul = ((1 shl 16) + div - 1) / div
    val wm1 = w - 1
    val hm1 = h - 1
    for (y in 0 until h) {
      val row = y * w
      var sr = 0
      var sg = 0
      var sb = 0
      var sa = 0
      for (i in -r..r) {
        val c = src[row + i.coerceIn(0, wm1)]
        sa += (c ushr 24) and 0xFF
        sr += (c ushr 16) and 0xFF
        sg += (c ushr 8) and 0xFF
        sb += c and 0xFF
      }
      for (x in 0 until w) {
        dst[row + x] =
          (((sa * mul) ushr 16) shl 24) or
          (((sr * mul) ushr 16) shl 16) or
          (((sg * mul) ushr 16) shl 8) or
          ((sb * mul) ushr 16)
        val addC = src[row + (x + r + 1).coerceIn(0, wm1)]
        val subC = src[row + (x - r).coerceIn(0, wm1)]
        sa += ((addC ushr 24) and 0xFF) - ((subC ushr 24) and 0xFF)
        sr += ((addC ushr 16) and 0xFF) - ((subC ushr 16) and 0xFF)
        sg += ((addC ushr 8) and 0xFF) - ((subC ushr 8) and 0xFF)
        sb += (addC and 0xFF) - (subC and 0xFF)
      }
    }
    for (x in 0 until w) {
      var sr = 0
      var sg = 0
      var sb = 0
      var sa = 0
      for (i in -r..r) {
        val c = dst[i.coerceIn(0, hm1) * w + x]
        sa += (c ushr 24) and 0xFF
        sr += (c ushr 16) and 0xFF
        sg += (c ushr 8) and 0xFF
        sb += c and 0xFF
      }
      for (y in 0 until h) {
        src[y * w + x] =
          (((sa * mul) ushr 16) shl 24) or
          (((sr * mul) ushr 16) shl 16) or
          (((sg * mul) ushr 16) shl 8) or
          ((sb * mul) ushr 16)
        val addC = dst[(y + r + 1).coerceIn(0, hm1) * w + x]
        val subC = dst[(y - r).coerceIn(0, hm1) * w + x]
        sa += ((addC ushr 24) and 0xFF) - ((subC ushr 24) and 0xFF)
        sr += ((addC ushr 16) and 0xFF) - ((subC ushr 16) and 0xFF)
        sg += ((addC ushr 8) and 0xFF) - ((subC ushr 8) and 0xFF)
        sb += (addC and 0xFF) - (subC and 0xFF)
      }
    }
  }

  /**
   * Draws the synthetic pill surface (true 3-pass separable Gaussian blur on a
   * smooth 0.5x buffer + dark/light-matched tint + crisp native-res hairline rim)
   * into the bar strip canvas so the lifted droplet lens refracts the navbar pill
   * and surrounding background cleanly.
   */
  private fun drawSyntheticPill(
    canvas: Canvas,
    bgBmp: Bitmap,
    barRectPx: Rect,
    stripTopPx: Int,
    tintRgb: FloatArray,
    tintMix: Float,
    blurDp: Float,
    density: Float,
  ) {
    val s = scale.toFloat()
    val left = barRectPx.left / s
    val top = (barRectPx.top - stripTopPx) / s
    val right = barRectPx.right / s
    val bottom = (barRectPx.bottom - stripTopPx) / s
    if (right <= left || bottom <= top) return
    val radius = (bottom - top) / 2f
    pillRect.set(left, top, right, bottom)
    val blurPx = blurDp * density / s
    if (blurPx >= 0.75f) {
      val margin = ceil(blurPx * 2.5f).toInt() + 4
      val srcL = max(0, left.toInt() - margin)
      val srcT = max(0, top.toInt() - margin)
      val srcR = min(bgBmp.width, ceil(right).toInt() + margin)
      val srcB = min(bgBmp.height, ceil(bottom).toInt() + margin)
      if (srcR > srcL && srcB > srcT) {
        // Use 0.5x scratch buffer at native 1x capture (1.0x if already downscaled)
        // followed by a 3-pass separable Gaussian box blur — smooth & 4x faster.
        val factor = if (scale == 1) 2 else 1
        val smallW = max(1, (srcR - srcL) / factor)
        val smallH = max(1, (srcB - srcT) / factor)
        var tmp = smallBmp
        if (tmp == null || tmp.isRecycled || tmp.width != smallW || tmp.height != smallH) {
          tmp?.recycle()
          tmp = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888)
          smallBmp = tmp
          smallCanvas = Canvas(tmp)
        }
        val needed = smallW * smallH
        if (blurPixels.size < needed) {
          blurPixels = IntArray(needed)
          blurTmp = IntArray(needed)
        }
        val sc = smallCanvas ?: return
        smallSrcRect.set(srcL, srcT, srcR, srcB)
        smallDstRect.set(0f, 0f, smallW.toFloat(), smallH.toFloat())
        sc.drawBitmap(bgBmp, smallSrcRect, smallDstRect, filterPaint)
        val blurR = (blurPx / factor * 0.9f).roundToInt().coerceIn(1, 14)
        tmp.getPixels(blurPixels, 0, smallW, 0, 0, smallW, smallH)
        repeat(3) { boxBlurPass(blurPixels, blurTmp, smallW, smallH, blurR) }
        tmp.setPixels(blurPixels, 0, smallW, 0, 0, smallW, smallH)
        pillPath.reset()
        pillPath.addRoundRect(pillRect, radius, radius, Path.Direction.CW)
        drawDstRect.set(srcL.toFloat(), srcT.toFloat(), srcR.toFloat(), srcB.toFloat())
        canvas.save()
        canvas.clipPath(pillPath)
        canvas.drawBitmap(tmp, null, drawDstRect, filterPaint)
        canvas.restore()
      }
    }
    val tintLum = 0.2126f * tintRgb[0] + 0.7152f * tintRgb[1] + 0.0722f * tintRgb[2]
    val isLight = tintLum > 0.3f
    if (isLight) {
      // Match iOS 27 frosted light pill cleanly (tintMix carries wash strength, not raw alpha).
      val alpha = (0.48f * tintMix).coerceIn(0.28f, 0.52f)
      tintPaint.color = Color.argb((alpha * 255f).roundToInt(), 248, 249, 252)
      canvas.drawRoundRect(pillRect, radius, radius, tintPaint)
      rimPaint.strokeWidth = max(1f, 0.9f * density / s)
      rimPaint.color = Color.argb(46, 0, 0, 0)
      canvas.drawRoundRect(pillRect, radius, radius, rimPaint)
    } else {
      // Match dark frosted bar (tint + subtle veil) so the bar edge refracts visibly inside the lens.
      val alpha = (tintMix + 0.20f).coerceIn(0.22f, 0.42f)
      tintPaint.color = Color.argb(
        (alpha * 255f).roundToInt().coerceIn(0, 255),
        (tintRgb[0] * 255f).roundToInt().coerceIn(0, 255),
        (tintRgb[1] * 255f).roundToInt().coerceIn(0, 255),
        (tintRgb[2] * 255f).roundToInt().coerceIn(0, 255),
      )
      canvas.drawRoundRect(pillRect, radius, radius, tintPaint)
      rimPaint.strokeWidth = max(1f, 0.9f * density / s)
      rimPaint.color = Color.argb(82, 255, 255, 255)
      canvas.drawRoundRect(pillRect, radius, radius, rimPaint)
    }
  }

  private fun resetTarget(target: StripCapture) {
    target.capturedFrame = -1L
    target.capturedBgFrame = -1L
    target.capturedStripTopPx = -1
    target.capturedStripHeightPx = -1
  }

  private fun disposeTarget(target: StripCapture) {
    target.bitmap?.recycle()
    target.bitmap = null
    target.canvas = null
    resetTarget(target)
    target.stripTopPx = 0
  }

  /** Drop the held frames so the next capture really captures. */
  fun invalidateFrame() {
    resetTarget(bg)
    resetTarget(bar)
    barSpecDirty = true
  }

  private fun dispose() {
    disposeTarget(bg)
    disposeTarget(bar)
    smallBmp?.recycle()
    smallBmp = null
    smallCanvas = null
    blurPixels = IntArray(0)
    blurTmp = IntArray(0)
    barRectValid = false
    barSpecDirty = true
    glassRects.clear()
  }

  companion object {
    private const val TAG = "SharedBackdrop"

    /**
     * BUILD 14: true when the last bar capture actually drew the
     * synthetic pill surface (false after a skip or a failed
     * capture). Read by GlassView for the debug readout — the
     * proof the pill is really in the bar strip. BUILD 16: the
     * plain-capture fallback is gone, so false now means "skipped
     * or failed", never "plain capture ran".
     */
    @Volatile
    var lastBarCaptureSynthetic = false

    /**
     * Strip margin above and below the union of the glass rects so the
     * enlarged lifted lens always has crisp background pixels available
     * above and below without wasting bitmap height.
     */
    const val STRIP_MARGIN_DP = 20f

    /** BUILD 11 — strip-height quantisation bucket, in dp. */
    const val STRIP_BUCKET_DP = 16f

    /**
     * True while a shared capture is traversing the hierarchy. Every
     * glass view short-circuits its draw() on this, so none of them
     * end up inside the backdrop.
     */
    @JvmStatic
    @Volatile
    var capturing = false
      private set

    private val byRoot = WeakHashMap<View, SharedBackdrop>()

    @Synchronized
    fun acquire(root: View, scale: Int): SharedBackdrop {
      val existing = byRoot[root]
      val cap = existing ?: SharedBackdrop(scale).also { byRoot[root] = it }
      cap.refCount++
      return cap
    }

    @Synchronized
    fun release(root: View?, cap: SharedBackdrop?) {
      if (cap == null) return
      cap.refCount--
      // Never let an unbalanced release dispose a bitmap other views
      // still hold.
      if (cap.refCount > 0) return
      if (cap.refCount < 0) {
        cap.refCount = 0
        return
      }
      if (root != null) byRoot.remove(root)
      cap.dispose()
    }
  }
}
