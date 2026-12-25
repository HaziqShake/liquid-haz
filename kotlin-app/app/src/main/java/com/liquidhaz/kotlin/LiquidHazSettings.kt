package com.liquidhaz.kotlin

import androidx.annotation.DrawableRes

data class LiquidHazSettings(
    val isDark: Boolean = true,
    val liteMode: Boolean = false,
    val barBlur: Float = 45f,
    val refractionStrength: Float = 0.65f,
    val edgeLight: Float = 0.85f,
    val legibilityVeil: Float = 0.22f,
    val barHeightDp: Float = 64f,
    val shrunkHeightDp: Float = 50f,
    val barWidthPct: Float = 0.90f,
    val shrunkWidthPct: Float = 0.70f,
    val holdDelayMs: Long = 150L,
)

data class BackgroundOption(
    val id: String,
    val label: String,
    @DrawableRes val resId: Int,
    val isLightScene: Boolean = false,
)

val BACKGROUND_OPTIONS = listOf(
    BackgroundOption("vivid-aurora", "Aurora", R.drawable.bg_vivid_aurora, false),
    BackgroundOption("daylight-white", "Light UI", R.drawable.bg_daylight_white, true),
    BackgroundOption("oled-dark", "OLED", R.drawable.bg_oled_dark, false),
    BackgroundOption("editorial-feed", "Feed", R.drawable.bg_editorial_feed, true),
    BackgroundOption("neon-night", "Neon", R.drawable.bg_neon_night, false),
    BackgroundOption("alpine-day", "Alpine", R.drawable.bg_alpine_day, true),
    BackgroundOption("geometric-prism", "Prism", R.drawable.bg_geometric_prism, false),
    BackgroundOption("golden-coast", "Coast", R.drawable.bg_golden_coast, true),
)
