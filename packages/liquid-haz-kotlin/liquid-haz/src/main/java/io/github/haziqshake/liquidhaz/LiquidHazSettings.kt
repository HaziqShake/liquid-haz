package io.github.haziqshake.liquidhaz

/**
 * Configuration for Liquid Haz. Defaults match the reference React Native
 * and Kotlin Build 6 tuning.
 */
data class LiquidHazSettings(
    /** True for dark glass, false for light glass. */
    val isDark: Boolean = true,
    /** Opaque performance mode: skips live AGSL refraction and edge glow while preserving motion and 1.16x icon zoom. */
    val liteMode: Boolean = false,
    /** Blur slider (0..100). Converted to blurRadiusDp via barBlur * 0.06f (~2.7dp default). */
    val barBlur: Float = 45f,
    /** Refraction gate plus specular and caustic highlight strength (0..1). */
    val refractionStrength: Float = 0.65f,
    /** Fresnel hairline perimeter and dual-corner specular highlight intensity (0..1.5). */
    val edgeLight: Float = 0.85f,
    /** Adaptive legibility veil opacity in dark mode and wash boost in light mode (0..1). */
    val legibilityVeil: Float = 0.22f,
    /** Expanded bar height in dp. */
    val barHeightDp: Float = 64f,
    /** Shrunk bar height in dp when scrolled. */
    val shrunkHeightDp: Float = 50f,
    /** Expanded bar width as a fraction of container width. */
    val barWidthPct: Float = 0.90f,
    /** Shrunk bar width relative to expanded bar width. */
    val shrunkWidthPct: Float = 0.70f,
    /** Delay in milliseconds before touch-hold lifts the lens so quick taps never zoom. */
    val holdDelayMs: Long = 150L,
    /** When false (default), screen switching happens on lens release instead of while hovering/dragging. */
    val activateOnHover: Boolean = false,
)
