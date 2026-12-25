package io.github.haziqshake.liquidhaz

import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Tab item definition for [LiquidHazNavbar] and [LiquidHazTabs].
 */
data class LiquidHazTab(
    val key: String,
    val label: String,
    val icon: ImageVector,
)

/**
 * Low-level Liquid Haz floating pill navbar. Pass a [LiveBackdropCapture]
 * bound to a sibling content View that does NOT contain this composable so
 * GPU refraction records live pixels cleanly without feedback loops.
 */
@Composable
fun LiquidHazNavbar(
    tabs: List<LiquidHazTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    labelFraction: Float = 1f,
    settings: LiquidHazSettings = LiquidHazSettings(),
    capture: LiveBackdropCapture? = null,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val dropletPos = remember { Animatable(selectedIndex.toFloat()) }
    val lift = remember { Animatable(0f) }
    val platterOpacity = remember { Animatable(1f) }
    val barPress = remember { Animatable(0f) }
    val deformX = remember { Animatable(0f) }
    val deformY = remember { Animatable(0f) }
    val holdDeformX = remember { Animatable(0f) }
    val holdDeformY = remember { Animatable(0f) }
    val dragActive = remember { Animatable(0f) }

    var fingerPos by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var moveDir by remember { mutableFloatStateOf(1f) }
    var holdJob by remember { mutableStateOf<Job?>(null) }

    fun triggerLiftImmediate() {
        scope.launch { lift.animateTo(1f, spring(stiffness = 632f, dampingRatio = 1f)) }
        scope.launch { platterOpacity.animateTo(0f, spring(stiffness = 632f, dampingRatio = 1f)) }
        scope.launch { barPress.animateTo(1f, spring(stiffness = 311f, dampingRatio = 0.593f)) }
        scope.launch {
            holdDeformX.animateTo(0.045f, tween(145, easing = FastOutSlowInEasing))
            holdDeformX.animateTo(-0.011f, tween(180, easing = FastOutSlowInEasing))
            holdDeformX.animateTo(0f, spring(stiffness = 210f, dampingRatio = 0.48f))
        }
        scope.launch {
            holdDeformY.animateTo(-0.052f, tween(145, easing = FastOutSlowInEasing))
            holdDeformY.animateTo(0.013f, tween(180, easing = FastOutSlowInEasing))
            holdDeformY.animateTo(0f, spring(stiffness = 210f, dampingRatio = 0.48f))
        }
    }

    fun releaseLift() {
        holdJob?.cancel()
        holdJob = null
        if (lift.value < 0.01f && barPress.value < 0.01f) {
            scope.launch {
                lift.snapTo(0f)
                barPress.snapTo(0f)
                platterOpacity.snapTo(1f)
                holdDeformX.snapTo(0f)
                holdDeformY.snapTo(0f)
            }
            return
        }
        scope.launch { lift.animateTo(0f, spring(stiffness = 632f, dampingRatio = 1f)) }
        scope.launch { barPress.animateTo(0f, spring(stiffness = 311f, dampingRatio = 0.593f)) }
        scope.launch { platterOpacity.animateTo(1f, spring(stiffness = 247f, dampingRatio = 1f)) }
        scope.launch {
            holdDeformX.animateTo(-0.028f, tween(120, easing = FastOutSlowInEasing))
            holdDeformX.animateTo(0f, spring(stiffness = 210f, dampingRatio = 0.48f))
        }
        scope.launch {
            holdDeformY.animateTo(0.032f, tween(120, easing = FastOutSlowInEasing))
            holdDeformY.animateTo(0f, spring(stiffness = 210f, dampingRatio = 0.48f))
        }
    }

    fun startGlide(target: Int) {
        val dist = target - dropletPos.value
        val absDist = abs(dist)
        if (absDist > 0.05f) {
            moveDir = if (dist >= 0f) 1f else -1f
            val amp = (0.56f + absDist * 0.22f).coerceAtMost(1f)
            val px = amp * 0.16f
            val py = amp * 0.19f
            scope.launch {
                deformX.animateTo(px, tween(115, easing = FastOutSlowInEasing))
                deformX.animateTo(-px * 0.28f, tween(220, easing = FastOutSlowInEasing))
                deformX.animateTo(0f, spring(stiffness = 210f, dampingRatio = 0.48f))
            }
            scope.launch {
                deformY.animateTo(-py, tween(115, easing = FastOutSlowInEasing))
                deformY.animateTo(py * 0.32f, tween(220, easing = FastOutSlowInEasing))
                deformY.animateTo(0f, spring(stiffness = 210f, dampingRatio = 0.48f))
            }
        }
        scope.launch {
            dropletPos.animateTo(target.toFloat(), spring(stiffness = 247f, dampingRatio = 0.85f))
        }
    }

    val barHeightDp = (settings.shrunkHeightDp + (settings.barHeightDp - settings.shrunkHeightDp) * labelFraction).dp
    val iconActive = if (settings.isDark) Color.White else Color(0xFF111111)
    val iconInactive = if (settings.isDark) Color(0xADFFFFFF) else Color(0x94000000)

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val fullBarW = maxWidth * settings.barWidthPct
        val barWidthDp = fullBarW * (settings.shrunkWidthPct + (1f - settings.shrunkWidthPct) * labelFraction)
        val slotW = barWidthDp / tabs.size
        val barWidthPx = with(density) { barWidthDp.toPx() }
        val slotPx = barWidthPx / tabs.size
        val inset = 4.dp
        val restH = barHeightDp - inset * 2
        val restW = (slotW - inset * 2).coerceAtLeast(restH)

        // Signed spring-lag deformation: zero on touch/tap, proportional to drag speed while dragging.
        val signedLag = (fingerPos - dropletPos.value) * moveDir * dragActive.value
        val norm = abs(signedLag) / (abs(signedLag) + 0.36f)
        val dirSign = if (signedLag >= 0f) 1f else -1f
        val dragSX = dirSign * norm * 0.55f
        val dragSY = -dirSign * norm * 0.38f

        val liftAddDp = (18f + (16f - 18f) * labelFraction) * lift.value
        val addSx = (restW.value + liftAddDp) / restW.value.coerceAtLeast(1f)
        val addSy = (restH.value + liftAddDp) / restH.value.coerceAtLeast(1f)
        val lensScaleX = (addSx * (1f + deformX.value + holdDeformX.value + dragSX)).coerceAtLeast(0.62f)
        val lensScaleY = (addSy * (1f + deformY.value + holdDeformY.value + dragSY)).coerceAtLeast(0.55f)
        val barScale = 1f + (14.58f * barPress.value / barWidthDp.value.coerceAtLeast(1f))

        val dropletOffsetPx = with(density) { (slotW * dropletPos.value + inset).toPx() }
        val insetPx = with(density) { inset.toPx() }

        Box(
            modifier = Modifier
                .width(barWidthDp)
                .height(barHeightDp)
                .graphicsLayer {
                    scaleX = barScale
                    scaleY = barScale
                }
                .pointerInput(tabs.size, barWidthPx, settings.holdDelayMs, settings.activateOnHover) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startX = down.position.x
                        var maxMoved = 0f
                        var liftedByDrag = false

                        // Keep dragActive strictly 0 on touch-down so taps never overstretch.
                        scope.launch { dragActive.snapTo(0f) }

                        holdJob?.cancel()
                        holdJob = scope.launch {
                            delay(settings.holdDelayMs)
                            triggerLiftImmediate()
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) {
                                holdJob?.cancel()
                                releaseLift()
                                if (maxMoved < 12f) {
                                    val target = floor(startX / slotPx).toInt().coerceIn(0, tabs.size - 1)
                                    fingerPos = target.toFloat()
                                    scope.launch { dragActive.snapTo(0f) }
                                    onSelect(target)
                                    startGlide(target)
                                } else {
                                    val target = (change.position.x / slotPx).toInt().coerceIn(0, tabs.size - 1)
                                    fingerPos = target.toFloat()
                                    scope.launch { dragActive.animateTo(0f, tween(100)) }
                                    onSelect(target)
                                    scope.launch {
                                        dropletPos.animateTo(target.toFloat(), spring(stiffness = 247f, dampingRatio = 0.85f))
                                    }
                                }
                                break
                            }
                            val dx = change.position.x - startX
                            maxMoved = maxOf(maxMoved, abs(dx))
                            if (maxMoved >= 12f) {
                                if (!liftedByDrag) {
                                    liftedByDrag = true
                                    holdJob?.cancel()
                                    triggerLiftImmediate()
                                    scope.launch { dragActive.animateTo(1f, tween(55)) }
                                }
                                val nextPos = (change.position.x / slotPx - 0.5f).coerceIn(0f, (tabs.size - 1).toFloat())
                                val step = nextPos - fingerPos
                                if (abs(step) > 0.01f) moveDir = if (step > 0f) 1f else -1f
                                fingerPos = nextPos
                                scope.launch {
                                    dropletPos.animateTo(nextPos, spring(stiffness = 576f, dampingRatio = 0.78f))
                                }
                                if (settings.activateOnHover) {
                                    val nearest = nextPos.roundToInt().coerceIn(0, tabs.size - 1)
                                    if (abs(nextPos - nearest) <= 0.28f && nearest != selectedIndex) {
                                        onSelect(nearest)
                                    }
                                }
                                change.consume()
                            }
                        }
                    }
                },
        ) {
            val tintMix = if (settings.isDark) 0.10f else (0.65f + settings.legibilityVeil * 1.1f).coerceAtMost(1f)

            // 1. Bar surface (Lite opaque or live AGSL glass).
            if (settings.liteMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(if (settings.isDark) Color(0xFF1C1C20) else Color(0xFFF4F4F7))
                        .border(
                            1.dp,
                            if (settings.isDark) Color(0x1FFFFFFF) else Color(0x1A000000),
                            CircleShape,
                        ),
                )
            } else {
                AndroidView(
                    factory = { ctx ->
                        LiquidHazGlassView(ctx, isDroplet = false).apply {
                            this.capture = capture
                        }
                    },
                    update = { view ->
                        view.blurRadiusDp = settings.barBlur * 0.06f
                        view.glowStrength = settings.refractionStrength
                        view.edgeLight = settings.edgeLight
                        view.tintMix = tintMix
                        view.isDark = settings.isDark
                        view.capture = capture
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                )

                // Legibility veil (dark mode overlay; light mode wash is handled inside AGSL).
                if (settings.isDark && settings.legibilityVeil > 0.001f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = settings.legibilityVeil)),
                    )
                }

                // Whole-bar press brightening (+11/255 white during lift).
                if (lift.value > 0.001f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = (11f / 255f) * lift.value)),
                    )
                }

                // TouchGlow: soft 93.dp radial white glow riding the droplet center while lifted.
                if (lift.value > 0.001f) {
                    val glowRadiusPx = with(density) { 93.dp.toPx() }
                    val restWPx = with(density) { restW.toPx() }
                    val glowAlpha = 0.16f * lift.value
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape),
                    ) {
                        val center = Offset(dropletOffsetPx + restWPx * 0.5f, size.height * 0.5f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White.copy(alpha = glowAlpha), Color.Transparent),
                                center = center,
                                radius = glowRadiusPx,
                            ),
                            radius = glowRadiusPx,
                            center = center,
                        )
                    }
                }
            }

            // 2. Resting selection platter (fades out on lift, returns slower on release).
            Box(
                modifier = Modifier
                    .offset { IntOffset(dropletOffsetPx.roundToInt(), insetPx.roundToInt()) }
                    .width(restW)
                    .height(restH)
                    .graphicsLayer {
                        alpha = platterOpacity.value
                        scaleX = (1f + deformX.value + dragSX).coerceAtLeast(0.62f)
                        scaleY = (1f + deformY.value + dragSY).coerceAtLeast(0.55f)
                    }
                    .clip(CircleShape)
                    .background(if (settings.isDark) Color(0x26FFFFFF) else Color(0x20000000)),
            )

            // 3. Lifted lens: always mounted so there is zero AndroidView recreation lag on hold.
            Box(
                modifier = Modifier
                    .offset { IntOffset(dropletOffsetPx.roundToInt(), insetPx.roundToInt()) }
                    .width(restW)
                    .height(restH)
                    .graphicsLayer {
                        alpha = lift.value
                        scaleX = lensScaleX
                        scaleY = lensScaleY
                    },
            ) {
                if (settings.liteMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(if (settings.isDark) Color(0x29FFFFFF) else Color(0x7AFFFFFF))
                            .border(
                                1.dp,
                                if (settings.isDark) Color(0x4DFFFFFF) else Color(0x29000000),
                                CircleShape,
                            ),
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            LiquidHazGlassView(ctx, isDroplet = true).apply {
                                this.capture = capture
                            }
                        },
                        update = { view ->
                            view.blurRadiusDp = settings.barBlur * 0.06f
                            view.glowStrength = settings.refractionStrength
                            view.edgeLight = settings.edgeLight
                            view.tintMix = tintMix
                            view.isDark = settings.isDark
                            view.capture = capture
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // EdgeLight: continuous hairline perimeter + dual opposite-corner radial specular rim.
            if (!settings.liteMode && settings.edgeLight > 0.001f) {
                val hairlineStrokePx = with(density) { 1.1.dp.toPx() }
                val specStrokePx = with(density) { 1.6.dp.toPx() }
                val el = settings.edgeLight.coerceIn(0f, 1.5f)
                val hairlineColor = if (settings.isDark) {
                    Color.White.copy(alpha = (0.24f * el).coerceAtMost(0.45f))
                } else {
                    Color.Black.copy(alpha = 0.11f)
                }
                val specAlpha = if (settings.isDark) (0.78f * el).coerceAtMost(1f) else (0.52f * el).coerceAtMost(0.85f)
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                ) {
                    val half = hairlineStrokePx * 0.5f
                    val pillSize = Size(size.width - hairlineStrokePx, size.height - hairlineStrokePx)
                    val corner = CornerRadius(pillSize.height * 0.5f, pillSize.height * 0.5f)
                    drawRoundRect(
                        color = hairlineColor,
                        topLeft = Offset(half, half),
                        size = pillSize,
                        cornerRadius = corner,
                        style = Stroke(width = hairlineStrokePx),
                    )
                    val specRadius = size.height * 1.4f
                    val specHalf = specStrokePx * 0.5f
                    val specSize = Size(size.width - specStrokePx, size.height - specStrokePx)
                    val specCorner = CornerRadius(specSize.height * 0.5f, specSize.height * 0.5f)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = specAlpha), Color.Transparent),
                            center = Offset(0f, 0f),
                            radius = specRadius,
                        ),
                        topLeft = Offset(specHalf, specHalf),
                        size = specSize,
                        cornerRadius = specCorner,
                        style = Stroke(width = specStrokePx),
                    )
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = specAlpha * 0.88f), Color.Transparent),
                            center = Offset(size.width, size.height),
                            radius = specRadius,
                        ),
                        topLeft = Offset(specHalf, specHalf),
                        size = specSize,
                        cornerRadius = specCorner,
                        style = Stroke(width = specStrokePx),
                    )
                }
            }

            // 4a. Unselected tab icons and labels (1.0x, fade cleanly beneath the lens capsule to prevent ghosts).
            val labelHeightDp = (14f * labelFraction).dp
            val labelGapDp = (2f * labelFraction).dp
            Row(modifier = Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, tab ->
                    val d = abs(dropletPos.value - index)
                    val prox = if (d >= 1f) 0f else 1f - d
                    val unselectedAlpha = (1f - prox * 1.9f).coerceAtLeast(0f)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .graphicsLayer { alpha = unselectedAlpha },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = iconInactive,
                            modifier = Modifier.size(24.dp),
                        )
                        if (labelFraction > 0.001f) {
                            Box(
                                modifier = Modifier
                                    .padding(top = labelGapDp)
                                    .height(labelHeightDp)
                                    .graphicsLayer {
                                        alpha = labelFraction
                                        clip = true
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = tab.label,
                                    color = iconInactive,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // 4b. Active tab content clipped strictly to the lens capsule and magnified 1.16x while lifted.
            val activeIconScale = 1f + 0.16f * lift.value
            val invScaleX = 1f / lensScaleX.coerceAtLeast(0.01f)
            val invScaleY = 1f / lensScaleY.coerceAtLeast(0.01f)
            Box(
                modifier = Modifier
                    .offset { IntOffset(dropletOffsetPx.roundToInt(), insetPx.roundToInt()) }
                    .width(restW)
                    .height(restH)
                    .graphicsLayer {
                        scaleX = lensScaleX
                        scaleY = lensScaleY
                        shape = CircleShape
                        clip = true
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = invScaleX
                            scaleY = invScaleY
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .wrapContentSize(align = Alignment.TopStart, unbounded = true)
                            .width(barWidthDp)
                            .height(barHeightDp)
                            .graphicsLayer {
                                translationX = -dropletOffsetPx
                                translationY = -insetPx
                            },
                    ) {
                        tabs.forEach { tab ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = activeIconScale
                                        scaleY = activeIconScale
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = iconActive,
                                    modifier = Modifier.size(24.dp),
                                )
                                if (labelFraction > 0.001f) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = labelGapDp)
                                            .height(labelHeightDp)
                                            .graphicsLayer {
                                                alpha = labelFraction
                                                clip = true
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = tab.label,
                                            color = iconActive,
                                            fontSize = 11.sp,
                                            lineHeight = 14.sp,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * High-level container that owns sibling content and navbar views so live GPU
 * refraction works out of the box with zero manual FrameLayout wiring.
 */
@Composable
fun LiquidHazTabs(
    tabs: List<LiquidHazTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    labelFraction: Float = 1f,
    settings: LiquidHazSettings = LiquidHazSettings(),
    content: @Composable (tab: LiquidHazTab, index: Int) -> Unit,
) {
    val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val stateHolder = remember { mutableStateOf<Triple<FrameLayout, LiveBackdropCapture, Pair<ComposeView, ComposeView>>?>(null) }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            val root = FrameLayout(ctx)
            val contentView = ComposeView(ctx)
            val overlayView = ComposeView(ctx)
            val capture = LiveBackdropCapture(contentView)

            root.addView(
                contentView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            root.addView(
                overlayView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            stateHolder.value = Triple(root, capture, contentView to overlayView)
            root
        },
        update = {
            val bundle = stateHolder.value ?: return@AndroidView
            val capture = bundle.second
            val (contentView, overlayView) = bundle.third
            val safeIndex = selectedIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))

            contentView.setContent {
                if (tabs.isNotEmpty()) {
                    content(tabs[safeIndex], safeIndex)
                }
            }
            overlayView.setContent {
                Box(modifier = Modifier.fillMaxSize()) {
                    LiquidHazNavbar(
                        tabs = tabs,
                        selectedIndex = safeIndex,
                        onSelect = onSelect,
                        labelFraction = labelFraction,
                        settings = settings,
                        capture = capture,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = navPad + 16.dp),
                    )
                }
            }
        },
        onRelease = {
            stateHolder.value?.second?.dispose()
            stateHolder.value = null
        },
    )
}
