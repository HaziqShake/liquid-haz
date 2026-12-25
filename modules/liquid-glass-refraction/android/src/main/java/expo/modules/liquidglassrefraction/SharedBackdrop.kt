// SPDX-License-Identifier: GPL-3.0
//
// One shared half-resolution backdrop strip capture per root view, used by
// the outer navbar GlassView (mode="bar").
//
// COST:
//  - ONE bitmap per root at half resolution (CAPTURE_SCALE = 2).
//  - Only the horizontal strip behind the navbar (plus STRIP_MARGIN_DP above
//    and below) is captured and clipped via Canvas.clipRect.
//  - Captured at most once per frame (keyed on root.drawingTime).
//  - Freed automatically when the last GlassView under the root unmounts.
//
// While a capture is running, `capturing` is true and GlassView.draw()
// short-circuits so the bar never refracts itself.

package expo.modules.liquidglassrefraction

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

internal class SharedBackdrop(private val scale: Int) {
  private var _bitmap: Bitmap? = null
  private var canvas: Canvas? = null
  private var capturedFrame = -1L
  private var capturedStripTopPx = -1
  private var capturedStripHeightPx = -1
  private var stripTopPx = 0

  val bitmap: Bitmap?
    get() = _bitmap

  /** Live glass views under this root. The bitmap dies with the last one. */
  var refCount = 0

  private val glassRects = mutableMapOf<Any, Rect>()

  fun bitmapOriginY(): Int = stripTopPx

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
    return Rect(0, max(0, top - marginPx), root.width, min(root.height, bottom + marginPx))
  }

  fun captureIfNeeded(root: View, frame: Long): Throwable? {
    val density = root.resources.displayMetrics.density
    val strip = stripFor(root, density)
    if (frame == capturedFrame &&
      strip.top == capturedStripTopPx &&
      strip.height() == capturedStripHeightPx
    ) {
      return null
    }
    val c = stripCanvas(strip, root, density) ?: return null
    val bmp = _bitmap ?: return null

    bmp.eraseColor(Color.TRANSPARENT)
    c.save()
    val s = 1f / scale
    c.scale(s, s)
    c.translate(0f, -strip.top.toFloat())
    c.clipRect(0f, strip.top.toFloat(), root.width.toFloat(), strip.bottom.toFloat())
    capturing = true
    return try {
      root.draw(c)
      capturedFrame = frame
      capturedStripTopPx = strip.top
      capturedStripHeightPx = strip.height()
      stripTopPx = strip.top
      null
    } catch (t: Throwable) {
      t
    } finally {
      capturing = false
      c.restore()
    }
  }

  private fun stripCanvas(strip: Rect, root: View, density: Float): Canvas? {
    val w = root.width / scale
    val bucketPx = (STRIP_BUCKET_DP * density).toInt().coerceAtLeast(1)
    val stripHPx = (ceil(strip.height().toDouble() / bucketPx) * bucketPx).toInt()
    val h = stripHPx / scale
    if (w <= 0 || h <= 0) return null
    var bmp = _bitmap
    if (bmp == null || bmp.isRecycled || bmp.width != w || bmp.height != h) {
      bmp?.recycle()
      bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      _bitmap = bmp
      canvas = Canvas(bmp)
    }
    return canvas
  }

  fun invalidateFrame() {
    capturedFrame = -1L
    capturedStripTopPx = -1
    capturedStripHeightPx = -1
  }

  private fun dispose() {
    _bitmap?.recycle()
    _bitmap = null
    canvas = null
    capturedFrame = -1L
    capturedStripTopPx = -1
    capturedStripHeightPx = -1
    stripTopPx = 0
    glassRects.clear()
  }

  companion object {
    const val STRIP_MARGIN_DP = 24f
    const val STRIP_BUCKET_DP = 16f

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
