package com.liquidhaz.kotlin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LiquidHazApp()
        }
    }
}

@Composable
private fun LiquidHazApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rootView = LocalView.current

    var settings by remember { mutableStateOf(LiquidHazSettings()) }
    var bgId by remember { mutableStateOf(BACKGROUND_OPTIONS.first().id) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }

    var updateInfo by remember { mutableStateOf<KotlinUpdateInfo?>(null) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableFloatStateOf(0f) }
    var updateStatus by remember { mutableStateOf<String?>(null) }

    val bg = remember(bgId) { BACKGROUND_OPTIONS.firstOrNull { it.id == bgId } ?: BACKGROUND_OPTIONS.first() }
    val listState = rememberLazyListState()
    val isShrunk by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 60 }
    }
    val labelFraction by animateFloatAsState(
        targetValue = if (isShrunk) 0f else 1f,
        animationSpec = tween(220),
        label = "labelFraction",
    )

    // Silent launch update check against kotlin-build-<N> releases.
    LaunchedEffect(Unit) {
        updateInfo = AppUpdater.checkForUpdate(BuildConfig.VERSION_CODE)
    }

    // Shared backdrop snapshot for API 33+ refraction.
    var backdropBmp by remember { mutableStateOf<Bitmap?>(null) }
    var backdropOriginY by remember { mutableIntStateOf(0) }

    LaunchedEffect(bgId, settings.isDark, settings.liteMode) {
        if (settings.liteMode) return@LaunchedEffect
        delay(80)
        val w = rootView.width
        val h = rootView.height
        if (w > 0 && h > 0) {
            val scale = LiquidHazGlassView.CAPTURE_SCALE
            val stripH = (180 * context.resources.displayMetrics.density).toInt().coerceAtMost(h)
            val top = (h - stripH).coerceAtLeast(0)
            val bmp = Bitmap.createBitmap(w / scale, stripH / scale, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.scale(1f / scale, 1f / scale)
            c.translate(0f, -top.toFloat())
            rootView.draw(c)
            backdropBmp = bmp
            backdropOriginY = top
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
                            .clickable { showSettings = !showSettings },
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

            items((1..14).toList()) { idx ->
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
                        text = "Scroll down to shrink Liquid Haz. Hold and drag the lens for squash and stretch.",
                        color = textSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
        }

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
            visible = showSettings,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navPad + 98.dp, start = 16.dp, end = 16.dp),
        ) {
            SettingsOverlay(
                settings = settings,
                onSettingsChange = { settings = it },
                bgId = bgId,
                onBgChange = { bgId = it },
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
                onClose = { showSettings = false },
            )
        }

        // Floating Liquid Haz Navbar.
        LiquidHazNavbar(
            tabs = DEMO_TABS,
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            labelFraction = labelFraction,
            settings = settings,
            backdropProvider = { backdropBmp to backdropOriginY },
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
    backdropProvider: () -> Pair<Bitmap?, Int>,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var dragging by remember { mutableStateOf(false) }
    var liftedTarget by remember { mutableFloatStateOf(0f) }
    var fingerPos by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var moveDir by remember { mutableFloatStateOf(1f) }
    var dragActiveTarget by remember { mutableFloatStateOf(0f) }

    val dropletPos by animateFloatAsState(
        targetValue = if (dragging) fingerPos else selectedIndex.toFloat(),
        animationSpec = if (dragging) {
            spring(stiffness = 576f, dampingRatio = 0.78f)
        } else {
            spring(stiffness = 247f, dampingRatio = 0.85f)
        },
        label = "dropletPos",
    )
    val lift by animateFloatAsState(
        targetValue = liftedTarget,
        animationSpec = spring(stiffness = 632f, dampingRatio = 1f),
        label = "lift",
    )
    val dragActive by animateFloatAsState(
        targetValue = dragActiveTarget,
        animationSpec = tween(75),
        label = "dragActive",
    )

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
        val liftAddDp = (18f + (16f - 18f) * labelFraction) * lift
        val signedLag = (fingerPos - dropletPos) * moveDir * dragActive
        val norm = abs(signedLag) / (abs(signedLag) + 0.36f)
        val sign = if (signedLag >= 0f) 1f else -1f
        val dragSX = sign * norm * 0.55f
        val dragSY = -sign * norm * 0.38f

        val barScale = 1f + (14.58f * lift / barWidthDp.value.coerceAtLeast(1f))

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
                        val holdJob = scope.launch {
                            delay(settings.holdDelayMs)
                            liftedTarget = 1f
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) {
                                holdJob.cancel()
                                val target = if (maxMoved < 12f) {
                                    floor(startX / slotPx).toInt().coerceIn(0, tabs.size - 1)
                                } else {
                                    (change.position.x / slotPx).toInt().coerceIn(0, tabs.size - 1)
                                }
                                onSelect(target)
                                fingerPos = target.toFloat()
                                dragging = false
                                liftedTarget = 0f
                                dragActiveTarget = 0f
                                break
                            }
                            val dx = change.position.x - startX
                            maxMoved = maxOf(maxMoved, abs(dx))
                            if (maxMoved >= 12f) {
                                holdJob.cancel()
                                liftedTarget = 1f
                                dragging = true
                                dragActiveTarget = 1f
                                val nextPos = (change.position.x / slotPx - 0.5f).coerceIn(0f, (tabs.size - 1).toFloat())
                                val step = nextPos - fingerPos
                                if (abs(step) > 0.01f) moveDir = if (step > 0f) 1f else -1f
                                fingerPos = nextPos
                                val nearest = nextPos.roundToInt().coerceIn(0, tabs.size - 1)
                                if (abs(nextPos - nearest) <= 0.28f && nearest != selectedIndex) {
                                    onSelect(nearest)
                                }
                                change.consume()
                            }
                        }
                    }
                },
        ) {
            // 1. Bar surface (Lite opaque or native AGSL glass).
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
                            this.backdropProvider = backdropProvider
                        }
                    },
                    update = { view ->
                        view.blurRadiusDp = settings.barBlur * 0.06f
                        view.glowStrength = settings.refractionStrength
                        view.isDark = settings.isDark
                        view.backdropProvider = backdropProvider
                        view.invalidate()
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                )
            }

            // 2. Resting selection platter.
            val lensOffsetX by animateDpAsState(
                targetValue = slotW * dropletPos + inset,
                animationSpec = spring(stiffness = 900f, dampingRatio = 1f),
                label = "lensOffsetX",
            )
            Box(
                modifier = Modifier
                    .offset { IntOffset(lensOffsetX.roundToPx(), inset.roundToPx()) }
                    .width(restW)
                    .height(restH)
                    .alpha(1f - lift)
                    .clip(CircleShape)
                    .background(if (settings.isDark) Color(0x26FFFFFF) else Color(0x20000000)),
            )

            // 3. Lifted lens (Lite opaque or native AGSL lens with dark-mode edge light).
            if (lift > 0.01f) {
                val lensW = (restW + liftAddDp.dp) * (1f + dragSX)
                val lensH = (restH + liftAddDp.dp) * (1f + dragSY)
                val extraX = (lensW - restW) / 2f
                val extraY = (lensH - restH) / 2f
                Box(
                    modifier = Modifier
                        .offset(x = lensOffsetX - extraX, y = inset - extraY)
                        .width(lensW.coerceAtLeast(24.dp))
                        .height(lensH.coerceAtLeast(24.dp))
                        .alpha(lift),
                ) {
                    if (settings.liteMode) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(if (settings.isDark) Color(0xFF2E2E34) else Color.White)
                                .border(
                                    1.dp,
                                    if (settings.isDark) Color(0x38FFFFFF) else Color(0x24000000),
                                    CircleShape,
                                ),
                        )
                    } else {
                        AndroidView(
                            factory = { ctx ->
                                LiquidHazGlassView(ctx, isDroplet = true).apply {
                                    this.backdropProvider = backdropProvider
                                }
                            },
                            update = { view ->
                                view.blurRadiusDp = settings.barBlur * 0.06f
                                view.glowStrength = settings.refractionStrength
                                view.isDark = settings.isDark
                                view.backdropProvider = backdropProvider
                                view.invalidate()
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // 4. Tab icons and labels with subtle 1.16x zoom on active tab while lifted.
            Row(modifier = Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, tab ->
                    val isSelected = index == selectedIndex
                    val iconScale = if (isSelected) 1f + 0.16f * lift else 1f
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = if (isSelected) iconActive else iconInactive,
                            modifier = Modifier.size(24.dp),
                        )
                        if (labelFraction > 0.05f) {
                            Text(
                                text = tab.label,
                                color = if (isSelected) iconActive else iconInactive,
                                fontSize = 11.sp,
                                modifier = Modifier.alpha(labelFraction),
                                maxLines = 1,
                            )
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
