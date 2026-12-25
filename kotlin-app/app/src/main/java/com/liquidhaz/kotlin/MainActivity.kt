package com.liquidhaz.kotlin

import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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

data class LiquidHazTab(
    val key: String,
    val label: String,
    val icon: ImageVector,
)

private val DEMO_TABS = listOf(
    LiquidHazTab("home", "Home", Icons.Rounded.Home),
    LiquidHazTab("explore", "Explore", Icons.Rounded.Explore),
    LiquidHazTab("library", "Library", Icons.Rounded.LibraryMusic),
    LiquidHazTab("search", "Search", Icons.Rounded.Search),
)

class MainActivity : ComponentActivity() {
    private var backdropCapture: LiveBackdropCapture? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val settingsState = mutableStateOf(LiquidHazSettings())
        val bgIdState = mutableStateOf(BACKGROUND_OPTIONS.first().id)
        val selectedTabState = mutableIntStateOf(0)
        val showSettingsState = mutableStateOf(false)
        val isShrunkState = mutableStateOf(false)

        val root = FrameLayout(this)

        // Separate content ComposeView so LiveBackdropCapture NEVER captures the navbar itself.
        val contentView = ComposeView(this).apply {
            setContent {
                ContentLayer(
                    settings = settingsState.value,
                    bgId = bgIdState.value,
                    selectedTab = selectedTabState.intValue,
                    isShrunkState = isShrunkState,
                    onToggleSettings = { showSettingsState.value = !showSettingsState.value },
                )
            }
        }

        val capture = LiveBackdropCapture(contentView)
        backdropCapture = capture

        // Overlay ComposeView holds the floating Liquid Haz navbar, settings sheet, and update banner.
        val overlayView = ComposeView(this).apply {
            setContent {
                OverlayLayer(
                    settingsState = settingsState,
                    bgIdState = bgIdState,
                    selectedTabState = selectedTabState,
                    showSettingsState = showSettingsState,
                    isShrunk = isShrunkState.value,
                    capture = capture,
                )
            }
        }

        root.addView(
            contentView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        root.addView(
            overlayView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        setContentView(root)
    }

    override fun onDestroy() {
        backdropCapture?.dispose()
        backdropCapture = null
        super.onDestroy()
    }
}

@Composable
private fun ContentLayer(
    settings: LiquidHazSettings,
    bgId: String,
    selectedTab: Int,
    isShrunkState: MutableState<Boolean>,
    onToggleSettings: () -> Unit,
) {
    val bg = remember(bgId) {
        BACKGROUND_OPTIONS.firstOrNull { it.id == bgId } ?: BACKGROUND_OPTIONS.first()
    }
    val listState: LazyListState = rememberLazyListState()

    // Delta-based scroll-to-shrink matching the React Native version:
    // near top -> expanded, scroll down -> shrink, scroll up anywhere -> expand.
    LaunchedEffect(listState) {
        var lastTotal = 0
        snapshotFlow {
            listState.firstVisibleItemIndex * 10000 + listState.firstVisibleItemScrollOffset
        }.collect { total ->
            val delta = total - lastTotal
            lastTotal = total
            if (total < 60) {
                isShrunkState.value = false
            } else if (delta > 6) {
                isShrunkState.value = true
            } else if (delta < -6) {
                isShrunkState.value = false
            }
        }
    }

    val statusPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cardBg = if (settings.isDark) Color(0x99121216) else Color(0xCCF7F7FA)
    val textPrimary = if (settings.isDark) Color.White else Color(0xFF111111)
    val textSecondary = if (settings.isDark) Color(0xB3FFFFFF) else Color(0x99000000)

    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(bg.resId),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                top = statusPad + 16.dp,
                bottom = navPad + 120.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Liquid Haz",
                            color = textPrimary,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Kotlin Build ${BuildConfig.VERSION_CODE} - ${DEMO_TABS[selectedTab].label}",
                            color = textSecondary,
                            fontSize = 13.sp,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(cardBg)
                            .clickable { onToggleSettings() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Settings",
                            tint = textPrimary,
                        )
                    }
                }
            }

            items((1..16).toList()) { idx ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(cardBg)
                        .padding(16.dp),
                ) {
                    Text(
                        text = "${DEMO_TABS[selectedTab].label} Card $idx",
                        color = textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Scroll down to shrink Liquid Haz and scroll up to expand it. Cards refract live behind the glass.",
                        color = textSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlayLayer(
    settingsState: MutableState<LiquidHazSettings>,
    bgIdState: MutableState<String>,
    selectedTabState: androidx.compose.runtime.MutableIntState,
    showSettingsState: MutableState<Boolean>,
    isShrunk: Boolean,
    capture: LiveBackdropCapture,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = settingsState.value

    var updateInfo by remember { mutableStateOf<KotlinUpdateInfo?>(null) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableFloatStateOf(0f) }
    var updateStatus by remember { mutableStateOf<String?>(null) }

    val labelFraction = remember { Animatable(1f) }
    LaunchedEffect(isShrunk) {
        labelFraction.animateTo(
            targetValue = if (isShrunk) 0f else 1f,
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        )
    }

    LaunchedEffect(Unit) {
        updateInfo = AppUpdater.checkForUpdate(BuildConfig.VERSION_CODE)
    }

    val statusPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(modifier = Modifier.fillMaxSize()) {
        // Top update banner when a newer kotlin-build-<N> release exists.
        AnimatedVisibility(
            visible = updateInfo != null,
            enter = slideInVertically { -it },
            exit = slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = statusPad + 12.dp, start = 16.dp, end = 16.dp),
        ) {
            val info = updateInfo
            if (info != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xEE18181C))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                ) {
                    Text(
                        text = "Kotlin Build ${info.buildNumber} available",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (updateDownloading) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Downloading ${(updateProgress * 100).roundToInt()}%",
                            color = Color(0xCCFFFFFF),
                            fontSize = 13.sp,
                        )
                    } else if (updateStatus != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(text = updateStatus!!, color = Color(0xFFFFB4AB), fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !updateDownloading,
                            onClick = {
                                if (!AppUpdater.canInstallPackages(context)) {
                                    AppUpdater.openInstallPermissionSettings(context)
                                    return@Button
                                }
                                updateDownloading = true
                                updateStatus = null
                                scope.launch {
                                    try {
                                        val file = AppUpdater.downloadAndVerify(context, info) { p ->
                                            updateProgress = p
                                        }
                                        AppUpdater.installApk(context, file)
                                    } catch (t: Throwable) {
                                        updateStatus = t.message ?: "Download failed"
                                    } finally {
                                        updateDownloading = false
                                    }
                                }
                            },
                        ) {
                            Text(if (updateDownloading) "Downloading" else "Install")
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { updateInfo = null }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text("Later", color = Color(0xCCFFFFFF), fontSize = 14.sp)
                        }
                    }
                }
            }
        }

        // Settings overlay sheet.
        AnimatedVisibility(
            visible = showSettingsState.value,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navPad + 98.dp, start = 16.dp, end = 16.dp),
        ) {
            SettingsOverlay(
                settings = settings,
                onSettingsChange = { settingsState.value = it },
                bgId = bgIdState.value,
                onBgChange = { bgIdState.value = it },
                updateChecking = updateChecking,
                onCheckUpdates = {
                    updateChecking = true
                    updateStatus = null
                    scope.launch {
                        val found = AppUpdater.checkForUpdate(BuildConfig.VERSION_CODE)
                        updateInfo = found
                        updateStatus = if (found == null) "Up to date (Build ${BuildConfig.VERSION_CODE})" else null
                        updateChecking = false
                    }
                },
                updateStatus = updateStatus,
                onClose = { showSettingsState.value = false },
            )
        }

        // Floating Liquid Haz Navbar.
        LiquidHazNavbar(
            tabs = DEMO_TABS,
            selectedIndex = selectedTabState.intValue,
            onSelect = { selectedTabState.intValue = it },
            labelFraction = labelFraction.value,
            settings = settings,
            capture = capture,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navPad + 16.dp),
        )
    }
}

@Composable
private fun LiquidHazNavbar(
    tabs: List<LiquidHazTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    labelFraction: Float,
    settings: LiquidHazSettings,
    capture: LiveBackdropCapture,
    modifier: Modifier = Modifier,
) {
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
                .pointerInput(tabs.size, barWidthPx, settings.holdDelayMs) {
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

            // 3. Lifted lens — always mounted so there is zero AndroidView recreation lag on hold.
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
            // Counter-scaled by (1 / lensScaleX, 1 / lensScaleY) so icons stay crisp during squash & stretch.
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

@Composable
private fun SettingsOverlay(
    settings: LiquidHazSettings,
    onSettingsChange: (LiquidHazSettings) -> Unit,
    bgId: String,
    onBgChange: (String) -> Unit,
    updateChecking: Boolean,
    onCheckUpdates: () -> Unit,
    updateStatus: String?,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xEB141416))
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Liquid Haz Settings", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            Text(
                "Done",
                color = Color.White,
                fontSize = 15.sp,
                modifier = Modifier.clickable { onClose() },
            )
        }
        Spacer(Modifier.height(10.dp))

        Text("Style", color = Color(0xCCFFFFFF), fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Liquid Haz", !settings.liteMode) { onSettingsChange(settings.copy(liteMode = false)) }
            Chip("Lite (Opaque)", settings.liteMode) { onSettingsChange(settings.copy(liteMode = true)) }
        }

        if (!settings.liteMode) {
            Spacer(Modifier.height(8.dp))
            Text("Blur: ${settings.barBlur.roundToInt()}", color = Color(0xCCFFFFFF), fontSize = 13.sp)
            Slider(
                value = settings.barBlur,
                onValueChange = { onSettingsChange(settings.copy(barBlur = it)) },
                valueRange = 0f..100f,
            )
            Text("Refraction: ${"%.2f".format(settings.refractionStrength)}", color = Color(0xCCFFFFFF), fontSize = 13.sp)
            Slider(
                value = settings.refractionStrength,
                onValueChange = { onSettingsChange(settings.copy(refractionStrength = it)) },
                valueRange = 0f..1f,
            )
            Text("Edge light: ${"%.2f".format(settings.edgeLight)}", color = Color(0xCCFFFFFF), fontSize = 13.sp)
            Slider(
                value = settings.edgeLight,
                onValueChange = { onSettingsChange(settings.copy(edgeLight = it)) },
                valueRange = 0f..1f,
            )
            Text("Veil: ${"%.2f".format(settings.legibilityVeil)}", color = Color(0xCCFFFFFF), fontSize = 13.sp)
            Slider(
                value = settings.legibilityVeil,
                onValueChange = { onSettingsChange(settings.copy(legibilityVeil = it)) },
                valueRange = 0f..1f,
            )
        }

        Spacer(Modifier.height(10.dp))
        Text("Mode", color = Color(0xCCFFFFFF), fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Dark", settings.isDark) { onSettingsChange(settings.copy(isDark = true)) }
            Chip("Light", !settings.isDark) { onSettingsChange(settings.copy(isDark = false)) }
        }

        Spacer(Modifier.height(10.dp))
        Text("Background", color = Color(0xCCFFFFFF), fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BACKGROUND_OPTIONS.chunked(4).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { opt ->
                        Chip(opt.label, bgId == opt.id) { onBgChange(opt.id) }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !updateChecking) { onCheckUpdates() }
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Check for updates", color = Color.White, fontSize = 14.sp)
            Text(if (updateChecking) "Checking..." else "Build ${BuildConfig.VERSION_CODE}", color = Color(0xAAFFFFFF), fontSize = 14.sp)
        }
        if (updateStatus != null) {
            Text(updateStatus, color = Color(0xAAFFFFFF), fontSize = 12.sp)
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) Color.White else Color(0x1FFFFFFF))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            color = if (selected) Color(0xFF111111) else Color(0xDDFFFFFF),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}
