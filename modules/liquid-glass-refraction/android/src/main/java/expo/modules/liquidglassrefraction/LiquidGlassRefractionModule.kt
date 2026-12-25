// SPDX-License-Identifier: GPL-3.0
//
// Expo module definition for the hardware liquid-glass view.
// The capsule refraction displacement model is adapted from
// GlassBarShader.kt in Anivio (https://github.com/mdtahseen7/Anivio)
// and react-native-liquid-glassmorphism, GPL-3.0.
//
// Android-only native view (GlassView, mode="bar" | "droplet") using a
// shared half-resolution strip capture (SharedBackdrop) drawn through a
// hardware RenderNode with a blur + AGSL RenderEffect chain.

package expo.modules.liquidglassrefraction

import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class LiquidGlassRefractionModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("LiquidGlassRefraction")

    AsyncFunction("getGlassDebug") {
      GlassDebugState.snapshot()
    }

    View(GlassView::class) {
      Name("GlassView")

      Prop("mode", GlassView.DEFAULT_MODE) { view: GlassView, mode: String ->
        view.setMode(mode)
      }

      Prop("glowStrength", GlassView.DEFAULT_GLOW_STRENGTH) { view: GlassView, glowStrength: Float ->
        view.setGlowStrength(glowStrength)
      }

      Prop("bendScale", GlassView.DEFAULT_BEND_SCALE) { view: GlassView, bendScale: Float ->
        view.setBendScale(bendScale)
      }

      Prop("tintMix", GlassView.DEFAULT_TINT_MIX) { view: GlassView, tintMix: Float ->
        view.setTintMix(tintMix)
      }

      Prop("tintColor", GlassView.DEFAULT_TINT_COLOR.map { it.toDouble() }) { view: GlassView, tintColor: List<Double> ->
        if (tintColor.size >= 3) {
          view.setTintColor(tintColor[0].toFloat(), tintColor[1].toFloat(), tintColor[2].toFloat())
        }
      }

      Prop("accentColor", GlassView.DEFAULT_ACCENT_COLOR.map { it.toDouble() }) { view: GlassView, accentColor: List<Double> ->
        if (accentColor.size >= 3) {
          view.setAccentColor(accentColor[0].toFloat(), accentColor[1].toFloat(), accentColor[2].toFloat())
        }
      }

      Prop("magnification", GlassView.DEFAULT_MAGNIFICATION) { view: GlassView, magnification: Float ->
        view.setMagnification(magnification)
      }

      Prop("held", false) { view: GlassView, held: Boolean ->
        view.setHeld(held)
      }

      Prop("blurRadius", GlassView.DEFAULT_BLUR_RADIUS_DP) { view: GlassView, blurRadius: Float ->
        view.setBlurRadius(blurRadius)
      }
    }
  }
}
