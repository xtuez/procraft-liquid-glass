package io.github.artcraftandroid.procraft.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.groups
import io.github.artcraftandroid.procraft.canvas.label
import io.github.artcraftandroid.procraft.core.Adjustment
import io.github.artcraftandroid.procraft.tr
import kotlin.math.roundToInt

internal enum class AdjustBrowserCategory(val title: String) {
    ALL("All"),
    COLOR_LIGHT("Color & Light"),
    BLUR("Blur"),
    DRAWING_EDGES("Drawing & Edges"),
    DISTORTION_WARP("Distortion & Warp"),
    MATTE_MASK_KEY("Matte & Key"),
    EFFECTS("Effects"),
    TOOLS("Tools"),
    PLUGINS("Plugins"),
}

internal enum class FxSliderTrack { DEFAULT, HUE, TEMP, TINT }

internal sealed interface FxControl {
    val label: String
    data class Slider(val index: Int, override val label: String, val track: FxSliderTrack = FxSliderTrack.DEFAULT) : FxControl
    data class ColorPick(val slot: Int, override val label: String) : FxControl
    data class Toggle(val index: Int, override val label: String) : FxControl
    data class Choice(val index: Int, override val label: String, val offLabel: String, val onLabel: String) : FxControl
    data class Dropdown(val index: Int, override val label: String, val options: List<String>) : FxControl
}

internal data class FxMeta(val cat: AdjustBrowserCategory, val desc: String, val controls: List<FxControl>)

private fun sl(i: Int, label: String, track: FxSliderTrack = FxSliderTrack.DEFAULT) = FxControl.Slider(i, label, track)
private fun col(slot: Int, label: String) = FxControl.ColorPick(slot, label)
private fun tog(i: Int, label: String) = FxControl.Toggle(i, label)
private fun seg(i: Int, label: String, a: String, b: String) = FxControl.Choice(i, label, a, b)
private fun drop(i: Int, label: String, opts: List<String>) = FxControl.Dropdown(i, label, opts)

private val BLEND_MODES = listOf("Normal", "Multiply", "Screen", "Overlay")
private val PALETTE_NAMES = listOf("Game Boy", "Cyberpunk", "Sunset", "Pastel", "Nord", "Vintage", "Vaporwave", "Thermal")

private val HUE_RAINBOW = listOf(
    Color(0xFFFF2A2A), Color(0xFFFFD400), Color(0xFF1FD655),
    Color(0xFF00D8FF), Color(0xFF2B5BFF), Color(0xFFD629FF), Color(0xFFFF2A2A),
)
private val TEMP_GRAD = listOf(Color(0xFF3E8BFF), Color(0xFFF5F6FA), Color(0xFFFF9B3A))
private val TINT_GRAD = listOf(Color(0xFF38D474), Color(0xFFF5F6FA), Color(0xFFE84CE0))

private fun hueColorAt(v: Float): Color = Color.hsv((v.coerceIn(0f, 1f) * 360f) % 360f, 0.88f, 0.96f)

private val FX_META: Map<Adjustment, FxMeta> = mapOf(
    // --- Color & Light (1..28) ---
    Adjustment.LEVELS to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Input/output black, gamma, white", listOf(sl(0, "Input Black"), sl(1, "Input White"), sl(2, "Gamma"), sl(3, "Output Black"), sl(4, "Output White"))),
    Adjustment.COLOR_TUNE to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Lift, gamma & gain color wheels", listOf(col(0, "Lift"), col(1, "Gamma"), col(2, "Gain"), sl(1, "Lift Amount"), sl(3, "Gamma Amount"), sl(5, "Gain Amount"), sl(6, "Lift Level"), sl(7, "Gain Level"))),
    Adjustment.SELECTIVE_HSL to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Shift a single color band", listOf(col(0, "Target Color"), sl(1, "Range"), sl(2, "Hue Shift", FxSliderTrack.HUE), sl(3, "Saturation"), sl(4, "Lightness"))),
    Adjustment.HIGHLIGHT_SHADOW to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Recover darks & brights", listOf(sl(0, "Highlights"), sl(1, "Shadows"), sl(2, "Mid Contrast"))),
    Adjustment.COLOR_TEMPERATURE to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Cool to warm white balance", listOf(sl(0, "Temperature", FxSliderTrack.TEMP), sl(1, "Tint", FxSliderTrack.TINT), sl(2, "Strength"))),
    Adjustment.CHANNEL_MIXER to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Per-channel gain & gamma", listOf(tog(6, "Monochrome"), sl(0, "Red Gain"), sl(1, "Green Gain"), sl(2, "Blue Gain"), sl(3, "Red Gamma"), sl(4, "Green Gamma"), sl(5, "Blue Gamma"))),
    Adjustment.SPLIT_TONE to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Tint shadows & highlights", listOf(col(0, "Shadows"), col(1, "Highlights"), sl(1, "Shadow Amount"), sl(3, "Highlight Amount"), sl(4, "Balance"))),
    Adjustment.DUOTONE to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Two-color graphic grade", listOf(col(0, "Shadow Color"), col(1, "Highlight Color"), sl(2, "Contrast"), sl(3, "Amount"))),
    Adjustment.COLOR_TINT to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Soft two-tone wash", listOf(col(0, "Shadow Color"), col(1, "Highlight Color"), sl(3, "Amount"))),
    Adjustment.COLORIZE to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Uniform color wash", listOf(col(0, "Color"), sl(2, "Amount"))),
    Adjustment.SEPIA to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Warm vintage tone", listOf(sl(0, "Amount"), sl(1, "Warmth"))),
    Adjustment.INVERT_COLOR to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Invert RGB channels", listOf(tog(1, "Red"), tog(2, "Green"), tog(3, "Blue"), sl(0, "Amount"))),
    Adjustment.POSTERIZE to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Quantize into flat bands", listOf(sl(0, "Levels"), sl(1, "Softness"), sl(2, "Amount"))),
    Adjustment.SPOT_COLOR to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Isolate one vivid color", listOf(col(0, "Keep Color"), sl(1, "Tolerance"), sl(2, "Feather"), sl(3, "Desaturate Others"), sl(4, "Boost Kept"))),
    Adjustment.REPLACE_COLOR to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Swap one color for another", listOf(col(0, "From Color"), col(1, "To Color"), sl(2, "Tolerance"), sl(3, "Feather"), sl(5, "Lightness"))),
    Adjustment.SPECTRAL_MAP to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Iridescent rainbow map", listOf(sl(0, "Phase", FxSliderTrack.HUE), sl(1, "Repeat"), sl(2, "Saturation"), sl(3, "Amount"))),
    Adjustment.RETRO_DITHER to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Ordered Bayer pixel dither", listOf(tog(3, "Monochrome"), sl(0, "Pixel Size"), sl(1, "Color Levels"), sl(2, "Dither"), sl(4, "Amount"))),
    Adjustment.PALETTE_MAP to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Curated 4-color palettes", listOf(drop(0, "Palette", PALETTE_NAMES), sl(1, "Dither"), sl(2, "Contrast"), sl(3, "Amount"))),
    Adjustment.SOFT_GLOW to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Dreamy highlight diffusion", listOf(sl(0, "Radius"), sl(1, "Threshold"), sl(2, "Intensity"), sl(3, "Contrast"), sl(4, "Warmth", FxSliderTrack.TEMP))),
    Adjustment.LIGHT_GLOW to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Luminous tinted bloom", listOf(col(0, "Tint Color"), sl(0, "Radius"), sl(1, "Threshold"), sl(2, "Intensity"), sl(4, "Tint Mix"))),
    Adjustment.DARK_GLOW to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Moody shadow halo", listOf(col(0, "Tint Color"), sl(0, "Radius"), sl(1, "Threshold"), sl(2, "Intensity"), sl(4, "Tint Mix"))),
    Adjustment.WARM_GLOW to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Golden soft haze", listOf(sl(0, "Radius"), sl(1, "Intensity"), sl(2, "Warmth", FxSliderTrack.TEMP), sl(3, "Softness"))),
    Adjustment.LIGHT_RAYS to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Volumetric god-rays", listOf(col(0, "Ray Tint"), sl(0, "Center X"), sl(1, "Center Y"), sl(2, "Reach"), sl(3, "Threshold"), sl(4, "Intensity"), sl(6, "Tint Mix"))),
    Adjustment.RADIAL_SHADOW to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Perspective directional shadow", listOf(col(0, "Shadow Color"), sl(0, "Light X"), sl(1, "Light Y"), sl(2, "Reach"), sl(3, "Opacity"), sl(4, "Fade"))),
    Adjustment.BUMP_MAP to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Relief surface lighting", listOf(sl(0, "Light Angle"), sl(1, "Height"), sl(2, "Ambient"), sl(3, "Shine"), sl(4, "Light Strength"))),
    Adjustment.FOUR_COLOR_GRADIENT to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "4-corner color wash", listOf(col(0, "Top Left"), col(1, "Top Right"), col(2, "Bottom Left"), col(3, "Bottom Right"), drop(6, "Blend Mode", BLEND_MODES), sl(5, "Opacity"))),
    Adjustment.GRADIENT_OVERLAY to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Linear or radial gradient tint", listOf(col(0, "Color 1"), col(1, "Color 2"), drop(5, "Blend Mode", BLEND_MODES), seg(6, "Shape", "Linear", "Radial"), sl(2, "Angle"), sl(3, "Scale"), sl(4, "Opacity"))),
    Adjustment.SOLID_COLOR_FX to FxMeta(AdjustBrowserCategory.COLOR_LIGHT, "Flat color fill & blend", listOf(col(0, "Fill Color"), drop(4, "Blend Mode", BLEND_MODES), sl(3, "Opacity"))),
    // --- Blur (29..40) ---
    Adjustment.BOX_BLUR to FxMeta(AdjustBrowserCategory.BLUR, "Uniform anisotropic blur", listOf(sl(0, "Radius"), sl(1, "Aspect"))),
    Adjustment.DIRECTIONAL_BLUR to FxMeta(AdjustBrowserCategory.BLUR, "Angled streak soften", listOf(sl(0, "Length"), sl(1, "Angle"))),
    Adjustment.SPIN_BLUR to FxMeta(AdjustBrowserCategory.BLUR, "Rotational radial blur", listOf(sl(0, "Center X"), sl(1, "Center Y"), sl(2, "Sweep"))),
    Adjustment.CHROMATIC_ZOOM_BLUR to FxMeta(AdjustBrowserCategory.BLUR, "RGB prism zoom blur", listOf(sl(0, "Center X"), sl(1, "Center Y"), sl(2, "Amount"), sl(3, "Chroma Split"))),
    Adjustment.VORTEX_BLUR to FxMeta(AdjustBrowserCategory.BLUR, "Swirling center blur", listOf(sl(0, "Center X"), sl(1, "Center Y"), sl(2, "Strength"), sl(3, "Radius"), sl(4, "Aberration"))),
    Adjustment.INNER_BLUR to FxMeta(AdjustBrowserCategory.BLUR, "Soften inside alpha edges", listOf(sl(0, "Radius"), sl(1, "Strength"), sl(2, "Edge Protect"))),
    Adjustment.DENOISE to FxMeta(AdjustBrowserCategory.BLUR, "Edge-preserving smooth", listOf(sl(0, "Strength"), sl(1, "Radius"), sl(2, "Detail"))),
    Adjustment.MOSAIC to FxMeta(AdjustBrowserCategory.BLUR, "Rectangular pixel tiles", listOf(sl(0, "Cell Size"), sl(1, "Aspect"), sl(2, "Gap"))),
    Adjustment.SMEAR to FxMeta(AdjustBrowserCategory.BLUR, "One-sided paint drag", listOf(sl(0, "Length"), sl(1, "Angle"), sl(2, "Decay"))),
    Adjustment.LINEAR_STREAKS to FxMeta(AdjustBrowserCategory.BLUR, "Directional light streaks", listOf(sl(0, "Angle"), sl(1, "Reach"), sl(2, "Threshold"), sl(3, "Intensity"))),
    Adjustment.ZOOM_STREAKS to FxMeta(AdjustBrowserCategory.BLUR, "Radiating bright streaks", listOf(sl(0, "Center X"), sl(1, "Center Y"), sl(2, "Reach"), sl(3, "Threshold"), sl(4, "Intensity"))),
    Adjustment.SPIN_STREAKS to FxMeta(AdjustBrowserCategory.BLUR, "Circular highlight streaks", listOf(sl(0, "Center X"), sl(1, "Center Y"), sl(2, "Sweep"), sl(3, "Threshold"), sl(4, "Intensity"))),
    // --- Drawing & Edges (41..56) ---
    Adjustment.OUTLINE to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Crisp contour stroke", listOf(col(0, "Stroke Color"), sl(0, "Width"), sl(4, "Opacity"), sl(5, "Softness"))),
    Adjustment.OUTER_GLOW to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Luminous outer alpha halo", listOf(col(0, "Glow Color"), sl(0, "Radius"), sl(1, "Intensity"), sl(2, "Hardness"))),
    Adjustment.INNER_GLOW to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Soft inner rim glow", listOf(col(0, "Glow Color"), sl(0, "Radius"), sl(1, "Intensity"))),
    Adjustment.EDGE_GLOW to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Neon glowing line edges", listOf(col(0, "Edge Color"), tog(4, "Own Color"), sl(0, "Threshold"), sl(1, "Glow Radius"), sl(2, "Strength"))),
    Adjustment.FIND_EDGES to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Sobel ink edge extract", listOf(tog(2, "Invert"), sl(0, "Strength"), sl(1, "Threshold"), sl(3, "Blend Original"))),
    Adjustment.EMBOSS to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Bas-relief carved edge", listOf(sl(0, "Angle"), sl(1, "Strength"), sl(2, "Height"), sl(3, "Color Mix"))),
    Adjustment.SMOOTH_BEVEL to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Rounded 3D lit bevel", listOf(sl(0, "Radius"), sl(1, "Angle"), sl(2, "Depth"), sl(3, "Highlight"), sl(4, "Shadow"))),
    Adjustment.SMOOTH_EDGES to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Clean & soften alpha contour", listOf(sl(0, "Smoothness"), sl(1, "Choke"), sl(2, "Crispness"))),
    Adjustment.ROUGHEN_EDGES to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Organic distressed edge", listOf(sl(0, "Strength"), sl(1, "Scale"), sl(2, "Detail"), sl(3, "Seed"))),
    Adjustment.CARTOON to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Cel-shaded bands & ink", listOf(sl(0, "Color Bands"), sl(1, "Edge Ink"), sl(2, "Sensitivity"), sl(3, "Saturation"))),
    Adjustment.CONTOUR_LINES to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Topographic alpha rings", listOf(col(0, "Line Color"), tog(5, "Show Original"), sl(0, "Line Count"), sl(1, "Line Width"), sl(2, "Spread"), sl(4, "Opacity"))),
    Adjustment.CONTOUR_GRADIENT to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Color gradient halo rings", listOf(col(0, "Inner Color"), col(1, "Outer Color"), tog(4, "Show Original"), sl(0, "Spread"), sl(3, "Opacity"))),
    Adjustment.HALFTONE_LINES to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Engraved screen lines", listOf(tog(4, "Colored"), sl(0, "Spacing"), sl(1, "Angle"), sl(2, "Contrast"), sl(3, "Strength"))),
    Adjustment.CMYK_HALFTONE to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Print CMYK screen dots", listOf(sl(0, "Dot Size"), sl(1, "Angle"), sl(2, "Strength"), sl(3, "Black Ink"))),
    Adjustment.ELECTRIC_EDGES to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Crackling plasma outline", listOf(col(0, "Bolt Color"), sl(0, "Thickness"), sl(1, "Distortion"), sl(2, "Detail"), sl(4, "Glow"), sl(5, "Seed"))),
    Adjustment.PIXEL_TILES to FxMeta(AdjustBrowserCategory.DRAWING_EDGES, "Beveled retro mosaic tiles", listOf(sl(0, "Tile Size"), sl(1, "Levels"), sl(2, "Gap"), sl(3, "Contrast"))),
    // --- Matte / Mask / Key (57..69) ---
    Adjustment.VIGNETTE to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Edge darkening or alpha mask", listOf(col(0, "Color"), tog(6, "Punch Alpha"), tog(7, "Invert"), sl(0, "Size"), sl(1, "Softness"), sl(2, "Strength"), sl(3, "Roundness"), sl(4, "Center X"), sl(5, "Center Y"))),
    Adjustment.MATTE_CHOKER to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Shrink or expand matte edges", listOf(tog(4, "Invert Alpha"), sl(0, "Blur Radius"), sl(1, "Choke"), sl(2, "Softness"), sl(3, "Edge Contrast"))),
    Adjustment.MATTE_FRINGE to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Clean or tint matte border halo", listOf(col(0, "Fringe Color"), tog(4, "Remove Halo"), sl(0, "Width"), sl(1, "Choke"), sl(2, "Softness"), sl(3, "Color Mix"))),
    Adjustment.CHROMA_KEY to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Remove target backdrop color", listOf(col(0, "Key Color"), tog(3, "Invert"), sl(0, "Tolerance"), sl(1, "Feather"), sl(2, "Despill"))),
    Adjustment.ADVANCED_CHROMA_KEY to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "HSV chroma key & spill clean", listOf(col(0, "Key Color"), tog(6, "Invert"), sl(0, "Hue Range"), sl(1, "Sat Floor"), sl(2, "Luma Floor"), sl(3, "Feather"), sl(4, "Spill Clean"), sl(5, "Edge Choke"))),
    Adjustment.KEY_SPILL_CLEANER to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Neutralize green/blue color spill", listOf(col(0, "Spill Color"), sl(0, "Tolerance"), sl(1, "Strength"), sl(2, "Luma Restore"), sl(3, "Desaturate"))),
    Adjustment.LUMA_KEY to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Key out darks or highlights", listOf(tog(3, "Invert"), tog(4, "Premultiply Cut"), sl(0, "Low Cut"), sl(1, "High Cut"), sl(2, "Feather"))),
    Adjustment.DIFFERENCE_MATTE to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Extract difference from color", listOf(col(0, "Matte Color"), tog(3, "Invert"), sl(0, "Tolerance"), sl(1, "Feather"), sl(2, "Boost"))),
    Adjustment.LUMA_STAMPER to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Turn brightness into alpha matte", listOf(col(0, "Tint Color"), tog(3, "Invert"), tog(4, "Use Tint"), sl(0, "Threshold"), sl(1, "Softness"), sl(2, "Contrast"))),
    Adjustment.SOLID_MATTE to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Solid matte silhouette fill", listOf(col(0, "Matte Color"), tog(2, "Invert Alpha"), tog(3, "Keep Color"), sl(0, "Opacity"), sl(1, "Alpha Boost"))),
    Adjustment.CROP_MATTE to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Rounded edge matte crop", listOf(tog(6, "Invert"), sl(0, "Left"), sl(1, "Right"), sl(2, "Top"), sl(3, "Bottom"), sl(4, "Feather"), sl(5, "Roundness"))),
    Adjustment.WIPE_MATTE to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Directional feathered wipe", listOf(tog(3, "Invert"), sl(0, "Progress"), sl(1, "Angle"), sl(2, "Feather"))),
    Adjustment.RADIAL_WIPE to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Clock-sweep radial alpha wipe", listOf(tog(5, "Counter-CW"), sl(0, "Progress"), sl(1, "Start Angle"), sl(2, "Center X"), sl(3, "Center Y"), sl(4, "Feather"))),
    // --- Distortion / Warp Batch 1 (70..85) ---
    Adjustment.GLASS_FX to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Turns layer shape into beveled glass", listOf(col(0, "Glass Color"), sl(0, "Bevel"), sl(1, "Refraction"), sl(2, "Light Angle"), sl(3, "Highlight"), sl(4, "Tint"), sl(5, "Dispersion"))),
    Adjustment.LIQUID_GLASS_FX to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Turns layer shape into liquid glass", listOf(col(0, "Glass Color"), sl(0, "Edge"), sl(1, "Bend"), sl(2, "Frost"), sl(3, "Rainbow Edge"), sl(4, "Light Angle"), sl(5, "Highlight"), sl(6, "Tint"))),
    Adjustment.BROKEN_GLASS to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Shatter glass with Progress slider", listOf(sl(0, "Progress"), sl(1, "Pieces"), sl(2, "Force"), sl(3, "Spin"), sl(4, "3D Tilt"), sl(5, "Gravity"), sl(6, "Impact X"), sl(7, "Impact Y"))),
    Adjustment.SWIRL_WARP to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Vortex rotational twist", listOf(sl(0, "Strength"), sl(1, "Radius"), sl(2, "Center X"), sl(3, "Center Y"))),
    Adjustment.PINCH_BULGE to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Inward pinch or outward bulge", listOf(sl(0, "Strength"), sl(1, "Radius"), sl(2, "Center X"), sl(3, "Center Y"))),
    Adjustment.INNER_PINCH_BULGE to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Localized core pinch or bulge", listOf(sl(0, "Strength"), sl(1, "Radius"), sl(2, "Softness"), sl(3, "Center X"), sl(4, "Center Y"))),
    Adjustment.FISHEYE_WARP to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Wide-angle spherical lens warp", listOf(sl(0, "Strength"), sl(1, "Zoom"), sl(2, "Center X"), sl(3, "Center Y"), sl(4, "Chroma Edge"))),
    Adjustment.SQUEEZE_WARP to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Directional anamorphic squeeze", listOf(sl(0, "Strength"), sl(1, "Angle"), sl(2, "Center X"), sl(3, "Center Y"))),
    Adjustment.POLAR_COORDINATES to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Rectangular to polar wrap", listOf(seg(0, "Mode", "To Polar", "To Rect"), sl(1, "Amount"), sl(2, "Angle"), sl(3, "Zoom"), sl(4, "Center X"), sl(5, "Center Y"))),
    Adjustment.WAVE_WARP to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Smooth sine wave distortion", listOf(sl(0, "Magnitude"), sl(1, "Spacing"), sl(2, "Angle"), sl(3, "Phase"), sl(4, "Warp Angle"))),
    Adjustment.RIPPLE_WARP to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Planar water ripple waves", listOf(sl(0, "Strength"), sl(1, "Frequency"), sl(2, "Angle"), sl(3, "Phase"), sl(4, "Sharpness"))),
    Adjustment.CIRCULAR_RIPPLE to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Concentric ring water ripples", listOf(sl(0, "Strength"), sl(1, "Frequency"), sl(2, "Decay"), sl(3, "Phase"), sl(4, "Center X"), sl(5, "Center Y"))),
    Adjustment.TURBULENT_DISPLACE to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Organic fractal turbulence warp", listOf(sl(0, "Strength"), sl(1, "Scale"), sl(2, "Detail"), sl(3, "Stretch"), sl(4, "Seed"))),
    Adjustment.NOISE_DISPLACE to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Fine frosted grain displacement", listOf(sl(0, "Strength"), sl(1, "Scale"), sl(2, "Axis Bias"), sl(3, "Seed"))),
    Adjustment.KALEIDOSCOPE to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Symmetrical prism mirror fold", listOf(tog(5, "Mirror Fold"), sl(0, "Segments"), sl(1, "Angle"), sl(2, "Zoom"), sl(3, "Center X"), sl(4, "Center Y"))),
    Adjustment.MIRROR_WARP to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Angled axis reflection", listOf(tog(4, "Flip Side"), sl(0, "Angle"), sl(1, "Offset"), sl(2, "Center X"), sl(3, "Center Y"))),
    Adjustment.PAGE_CURL to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Turn layer like a page (Progress)", listOf(col(0, "Back Color"), sl(0, "Progress"), sl(1, "Radius"), sl(2, "Angle"), sl(3, "Shine"), sl(4, "Shadow"), sl(5, "Back Opacity"))),
    Adjustment.CURL_WARP to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Roll layer into cylinder (Progress)", listOf(seg(3, "From", "Left", "Right"), seg(4, "Direction", "Up", "Down"), sl(0, "Progress"), sl(1, "Radius"), sl(2, "Stretch"))),
    Adjustment.BEND_WARP to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Bend layer along a circular arc", listOf(drop(2, "Origin", listOf("Left", "Right", "Top", "Bottom")), sl(0, "Angle"), sl(1, "Start"))),
    Adjustment.STRETCH_SEGMENT to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Cut & stretch pixels into gap", listOf(sl(0, "Stretch"), sl(1, "Angle"), sl(2, "Offset"), sl(3, "Spread"))),
    Adjustment.VHS_FX to FxMeta(AdjustBrowserCategory.DISTORTION_WARP, "Analog VHS tape with Phase control", listOf(sl(0, "Phase"), sl(1, "Color Bleed"), sl(2, "Smear"), sl(3, "Scanlines"), sl(4, "Noise"), sl(5, "Tracking"), sl(6, "Wobble"), sl(7, "Saturation"))),
    Adjustment.VAPORIZE to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Dissolve into drifting dust (Progress)", listOf(col(0, "Dust Color"), tog(6, "Layer Color"), sl(0, "Progress"), sl(1, "Pixel Size"), sl(2, "Drift Dist"), sl(3, "Drift Angle"), sl(4, "Density"), sl(5, "Edge Softness"))),
    Adjustment.BLOCK_DISSOLVE to FxMeta(AdjustBrowserCategory.MATTE_MASK_KEY, "Random block cutout (Progress)", listOf(sl(0, "Progress"), sl(1, "Block Size"), sl(2, "Stretch X"), sl(3, "Stretch Y"), sl(4, "Fade"), sl(5, "Seed"))),
)

internal fun Adjustment.isFx(): Boolean = this in FX_META

internal fun Adjustment.browserCategory(): AdjustBrowserCategory =
    FX_META[this]?.cat ?: when (this) {
        Adjustment.HSB, Adjustment.BRIGHTNESS_CONTRAST, Adjustment.BLACK_AND_WHITE,
        Adjustment.COLOR_OFFSET, Adjustment.EXPOSURE, Adjustment.TRITONE,
        Adjustment.VIBRANCE, Adjustment.COLOR_BALANCE, Adjustment.CURVES,
        Adjustment.GRADIENT_MAP, Adjustment.THRESHOLD -> AdjustBrowserCategory.COLOR_LIGHT
        Adjustment.GAUSSIAN_BLUR, Adjustment.MOTION_BLUR, Adjustment.PERSPECTIVE_BLUR,
        Adjustment.UNSHARP_MASK, Adjustment.FAST_LENS_BLUR, Adjustment.CAMERA_LENS_BLUR -> AdjustBrowserCategory.BLUR
        Adjustment.LIQUIFY, Adjustment.CLONE -> AdjustBrowserCategory.TOOLS
        Adjustment.PLUGIN -> AdjustBrowserCategory.PLUGINS
        else -> AdjustBrowserCategory.EFFECTS
    }

internal fun Adjustment.shortDesc(): String =
    FX_META[this]?.desc ?: when (this) {
        Adjustment.HSB -> "Hue, saturation & brightness"
        Adjustment.BRIGHTNESS_CONTRAST -> "Overall light & punch"
        Adjustment.BLACK_AND_WHITE -> "Per-color monochrome mix"
        Adjustment.COLOR_OFFSET -> "Shift RGB channels"
        Adjustment.EXPOSURE -> "Stops, offset & gamma"
        Adjustment.TRITONE -> "3-band tonal coloring"
        Adjustment.VIBRANCE -> "Smart saturation boost"
        Adjustment.COLOR_BALANCE -> "Shadow, mid, highlight tint"
        Adjustment.CURVES -> "Custom tonal response"
        Adjustment.GRADIENT_MAP -> "Map luminance to gradient"
        Adjustment.THRESHOLD -> "Two-tone ink cutoff"
        Adjustment.GAUSSIAN_BLUR -> "Smooth Gaussian soften"
        Adjustment.MOTION_BLUR -> "Linear motion streak"
        Adjustment.PERSPECTIVE_BLUR -> "Focal directional zoom"
        Adjustment.UNSHARP_MASK -> "Crisp detail sharpening"
        Adjustment.FAST_LENS_BLUR -> "Polygonal bokeh blur"
        Adjustment.CAMERA_LENS_BLUR -> "Optical aperture blur"
        Adjustment.NOISE -> "Clouds, billows & grain"
        Adjustment.SHARPEN -> "Edge micro-contrast"
        Adjustment.BLOOM -> "Bright screen glow"
        Adjustment.DEEP_GLOW -> "Multi-pass exponential glow"
        Adjustment.GLITCH -> "Digital artifact & wave"
        Adjustment.HALFTONE -> "Classic comic screen dots"
        Adjustment.CHROMATIC_ABERRATION -> "Optical RGB fringe split"
        Adjustment.DROP_SHADOW -> "Soft cast layer shadow"
        Adjustment.LONG_SHADOW -> "Flat graphic extruded shadow"
        Adjustment.REPEATER -> "3D radial & linear copies"
        Adjustment.LIQUIFY -> "Interactive push & twirl"
        Adjustment.CLONE -> "Paint from sampled source"
        Adjustment.PLUGIN -> "Plugin filter"
        else -> ""
    }

@Composable
fun FxPanel(vm: CanvasViewModel, a: Adjustment, modifier: Modifier = Modifier) {
    val controls = FX_META[a]?.controls.orEmpty()
    if (controls.isEmpty()) return
    val vals = vm.fxAdjust
    val colors = vm.fxColors
    val isLight = Pc.light
    val ink = if (isLight) Color(0xFF1A1C22) else Color(0xFFF2F3F7)
    val subInk = if (isLight) Color(0xFF4A4E58) else Color(0xFFC5C9D4)
    val chipBg = if (isLight) Color(0x96FFFFFF) else Color(0x552B2E38)
    val chipEdge = if (isLight) Color(0xB0FFFFFF) else Color(0x34FFFFFF)

    val topControls = remember(controls) { controls.filterNot { it is FxControl.Slider } }
    val sliders = remember(controls) { controls.filterIsInstance<FxControl.Slider>() }

    var activeColorPopup by remember(a) { mutableStateOf<Int?>(null) }
    var activeColorTitle by remember(a) { mutableStateOf("") }
    var activeColorAnchor by remember(a) { mutableStateOf(Rect.Zero) }
    var activeDropdownIdx by remember(a) { mutableStateOf<Int?>(null) }

    fun slotColor(slot: Int): Color {
        val base = slot.coerceIn(0, 3) * 3
        return Color(
            colors.getOrElse(base) { 1f }.coerceIn(0f, 1f),
            colors.getOrElse(base + 1) { 1f }.coerceIn(0f, 1f),
            colors.getOrElse(base + 2) { 1f }.coerceIn(0f, 1f),
        )
    }

    activeColorPopup?.let { slot ->
        TextColorOverlayPopup(
            title = activeColorTitle,
            initialColor = slotColor(slot),
            anchorRect = activeColorAnchor,
            onColorChange = { c ->
                vm.fxColorTarget = slot
                vm.setFxColor(slot, c.red, c.green, c.blue)
            },
            onClose = { activeColorPopup = null },
        )
    }

    @Composable
    fun TopControlItem(ctrl: FxControl, mod: Modifier) {
        when (ctrl) {
            is FxControl.ColorPick -> {
                val colNow = slotColor(ctrl.slot)
                val boxAnchor = remember { mutableStateOf(Rect.Zero) }
                val pickingThis = vm.fxEyedropperSlot == ctrl.slot
                Row(
                    mod
                        .height(38.dp)
                        .clip(SmoothRoundedCornerShape(13.dp))
                        .background(chipBg)
                        .border(0.8.dp, chipEdge, SmoothRoundedCornerShape(13.dp))
                        .padding(start = 10.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text(ctrl.label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    // Text-Style-style rounded square color swatch
                    Box(
                        Modifier
                            .size(26.dp)
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInWindow()
                                boxAnchor.value = Rect(pos.x, pos.y, pos.x + coords.size.width, pos.y + coords.size.height)
                            }
                            .clip(SmoothRoundedCornerShape(7.dp))
                            .background(colNow)
                            .drawBehind {
                                drawRoundRect(
                                    color = if (activeColorPopup == ctrl.slot) Pc.Accent else Color.White,
                                    style = Stroke(width = 2.dp.toPx()),
                                    cornerRadius = CornerRadius(7.dp.toPx()),
                                )
                            }
                            .clickable {
                                vm.fxEyedropperSlot = null
                                vm.fxColorTarget = ctrl.slot
                                activeColorTitle = ctrl.label
                                activeColorAnchor = boxAnchor.value
                                activeColorPopup = if (activeColorPopup == ctrl.slot) null else ctrl.slot
                            },
                    )
                    // Eyedropper button right beside the color swatch
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(if (pickingThis) Pc.Accent else if (isLight) Color(0x16000000) else Color(0x22FFFFFF))
                            .clickable {
                                activeColorPopup = null
                                vm.toggleFxEyedropper(ctrl.slot)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            PcIcons.GestureEyedropper,
                            contentDescription = tr("Eyedropper"),
                            tint = if (pickingThis) Color.White else ink,
                            modifier = Modifier.requiredSize(22.dp),
                        )
                    }
                }
            }

            is FxControl.Toggle -> {
                val checked = vals.getOrElse(ctrl.index) { 0f } >= 0.5f
                Row(
                    mod
                        .height(38.dp)
                        .clip(SmoothRoundedCornerShape(13.dp))
                        .background(chipBg)
                        .border(0.8.dp, chipEdge, SmoothRoundedCornerShape(13.dp))
                        .clickable { vm.setFxParam(ctrl.index, if (checked) 0f else 1f) }
                        .padding(start = 11.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(ctrl.label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    Switch(checked = checked, enabled = true)
                }
            }

            is FxControl.Choice -> {
                val on = vals.getOrElse(ctrl.index) { 0f } >= 0.5f
                Row(
                    mod
                        .height(38.dp)
                        .clip(SmoothRoundedCornerShape(13.dp))
                        .background(chipBg)
                        .border(0.8.dp, chipEdge, SmoothRoundedCornerShape(13.dp))
                        .padding(start = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(ctrl.label, color = subInk, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    Row(
                        Modifier
                            .height(30.dp)
                            .clip(SmoothRoundedCornerShape(10.dp))
                            .background(if (isLight) Color(0x16000000) else Color(0x24FFFFFF))
                            .padding(2.dp),
                    ) {
                        for ((lbl, isOn) in listOf(ctrl.offLabel to false, ctrl.onLabel to true)) {
                            val active = on == isOn
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .clip(SmoothRoundedCornerShape(8.dp))
                                    .background(if (active) Pc.Accent else Color.Transparent)
                                    .clickable { vm.setFxParam(ctrl.index, if (isOn) 1f else 0f) }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(lbl, color = if (active) Color.White else ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }

            is FxControl.Dropdown -> {
                val v = vals.getOrElse(ctrl.index) { 0f }
                val curIdx = (v * ctrl.options.size).toInt().coerceIn(0, ctrl.options.lastIndex)
                val open = activeDropdownIdx == ctrl.index
                val density = LocalDensity.current
                val liftPx = with(density) { 46.dp.roundToPx() }
                Box(mod) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .clip(SmoothRoundedCornerShape(13.dp))
                            .background(chipBg)
                            .border(0.8.dp, if (open) Pc.Accent else chipEdge, SmoothRoundedCornerShape(13.dp))
                            .clickable { activeDropdownIdx = if (open) null else ctrl.index }
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(ctrl.label, color = subInk, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        Spacer(Modifier.weight(1f))
                        Text(ctrl.options[curIdx], color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(PcIcons.ChevronDown, contentDescription = null, tint = subInk, modifier = Modifier.size(16.dp))
                    }
                    if (open) {
                        PcPopup(
                            alignment = Alignment.BottomCenter,
                            offset = IntOffset(0, -liftPx),
                            onDismissRequest = { activeDropdownIdx = null },
                            properties = PopupProperties(focusable = true),
                        ) {
                            Column(
                                Modifier
                                    .width(204.dp)
                                    .heightIn(max = 280.dp)
                                    .liquidGlassMenu(18.dp, overPanel = true)
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = 6.dp),
                            ) {
                                ctrl.options.forEachIndexed { oi, opt ->
                                    val chosen = oi == curIdx
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(38.dp)
                                            .background(if (chosen) Pc.Accent else Color.Transparent)
                                            .clickable {
                                                vm.setFxParam(ctrl.index, (oi + 0.5f) / ctrl.options.size.toFloat())
                                                activeDropdownIdx = null
                                            }
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(opt, color = if (chosen) Color.White else ink, fontSize = 14.sp, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1)
                                        if (chosen) Icon(PcIcons.Tick, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            is FxControl.Slider -> Unit
        }
    }

    @Composable
    fun SliderItem(spec: FxControl.Slider, mod: Modifier) {
        val v = vals.getOrElse(spec.index) { 0.5f }
        val track = when (spec.track) {
            FxSliderTrack.HUE -> Brush.horizontalGradient(HUE_RAINBOW)
            FxSliderTrack.TEMP -> Brush.horizontalGradient(TEMP_GRAD)
            FxSliderTrack.TINT -> Brush.horizontalGradient(TINT_GRAD)
            FxSliderTrack.DEFAULT -> Brush.horizontalGradient(listOf(Color(0xFF1F2229), Color(0xFFF3F5FA)))
        }
        val knob: (Float) -> Color = when (spec.track) {
            FxSliderTrack.HUE -> ::hueColorAt
            FxSliderTrack.TEMP -> { t -> if (t < 0.5f) lerp(TEMP_GRAD[0], TEMP_GRAD[1], t * 2f) else lerp(TEMP_GRAD[1], TEMP_GRAD[2], (t - 0.5f) * 2f) }
            FxSliderTrack.TINT -> { t -> if (t < 0.5f) lerp(TINT_GRAD[0], TINT_GRAD[1], t * 2f) else lerp(TINT_GRAD[1], TINT_GRAD[2], (t - 0.5f) * 2f) }
            FxSliderTrack.DEFAULT -> { t -> lerp(Color(0xFF282C36), Color.White, t) }
        }
        HsbRow(spec.label, v, track, knob, mod) { vm.setFxParam(spec.index, it) }
    }

    val wide = widePanels()
    val topCols = if (wide) minOf(topControls.size, 4).coerceAtLeast(1) else minOf(topControls.size, 2).coerceAtLeast(1)
    val topRows = if (topControls.isEmpty()) emptyList() else topControls.chunked(topCols)

    if (wide) {
        val perCol = if (sliders.isEmpty()) 0 else (sliders.size + 1) / 2
        val left = sliders.take(perCol)
        val right = sliders.drop(perCol)
        Column(
            modifier
                .offset(y = (-25).dp)
                .width(961.dp)
                .heightIn(min = 84.dp, max = 330.dp)
                .glassPanelSurface(33.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (rowItems in topRows) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (c in rowItems) TopControlItem(c, Modifier.weight(1f))
                }
            }
            if (sliders.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (s in left) SliderItem(s, Modifier.fillMaxWidth())
                    }
                    if (right.isNotEmpty()) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (s in right) SliderItem(s, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    } else {
        Column(
            modifier
                .offset(y = (-25).dp)
                .width(532.dp)
                .heightIn(min = 90.dp, max = 360.dp)
                .glassPanelSurface(33.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (rowItems in topRows) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (c in rowItems) TopControlItem(c, Modifier.weight(1f))
                }
            }
            for (s in sliders) SliderItem(s, Modifier.fillMaxWidth())
        }
    }
}

/** Browse-All-Fonts-style centered Liquid Glass popup for Adjustments with category sidebar & search. */
@Composable
fun AdjustmentsBrowserDialog(
    vm: CanvasViewModel,
    open: Boolean = true,
    onDismiss: () -> Unit,
) {
    RustGlassModalOverlay(open = open, onDismiss = onDismiss, triggerKey = "adjustments_browser", corner = 26.dp) { modalMod ->
    val allAdjustments = remember { Adjustment.groups.flatten() }
    val pluginFilters = remember { vm.plugins.filters() }
    val pluginActions = remember { vm.plugins.actionsIn(io.github.artcraftandroid.procraft.core.PluginPlace.ADJUSTMENTS) }
    val hasPlugins = pluginFilters.isNotEmpty() || pluginActions.isNotEmpty()

    val categories = remember(hasPlugins) {
        buildList {
            add(AdjustBrowserCategory.ALL)
            add(AdjustBrowserCategory.COLOR_LIGHT)
            add(AdjustBrowserCategory.BLUR)
            add(AdjustBrowserCategory.DRAWING_EDGES)
            add(AdjustBrowserCategory.DISTORTION_WARP)
            add(AdjustBrowserCategory.MATTE_MASK_KEY)
            add(AdjustBrowserCategory.EFFECTS)
            add(AdjustBrowserCategory.TOOLS)
            if (hasPlugins) add(AdjustBrowserCategory.PLUGINS)
        }
    }

    var selectedCategory by remember { mutableStateOf(AdjustBrowserCategory.COLOR_LIGHT) }
    var query by remember { mutableStateOf("") }
    var asAdjustmentLayer by remember { mutableStateOf(false) }

    val isLight = Pc.light
    val glassOn = !Pc.disableLiquidGlass
    val cardBg = when {
        !glassOn -> if (isLight) Color(0xFFEBEBEB) else Color(0xFF272727)
        isLight -> Color(0x48FFFFFF)
        else -> Color(0x281E2028)
    }
    val tileBg = when {
        !glassOn -> if (isLight) Color(0xFFFFFFFF) else Color(0xFF2E3038)
        isLight -> Color(0x6EFFFFFF)
        else -> Color(0x3A282B34)
    }
    val cardEdge = if (!glassOn) {
        if (isLight) Color(0xFFDADADA) else Color(0xFF373737)
    } else if (isLight) {
        Color(0x80FFFFFF)
    } else {
        Color(0x24FFFFFF)
    }
    val ink = if (isLight) Color(0xFF141518) else Color(0xFFF2F3F5)
    val subInk = if (isLight) Color(0xFF565A64) else Color(0xFFB0B4BE)
    val accent = Pc.Accent
    val dialogShape = SmoothRoundedCornerShape(26.dp)
    val paneShape = SmoothRoundedCornerShape(18.dp)

    fun countFor(cat: AdjustBrowserCategory): Int = when (cat) {
        AdjustBrowserCategory.ALL -> allAdjustments.size
        AdjustBrowserCategory.PLUGINS -> pluginFilters.size + pluginActions.size
        else -> allAdjustments.count { it.browserCategory() == cat }
    }

    fun launchAdjustment(a: Adjustment) {
        if (asAdjustmentLayer && a != Adjustment.LIQUIFY && a != Adjustment.CLONE) {
            vm.closePanels()
            vm.addAdjustmentLayerWith(a)
        } else {
            vm.startAdjustment(a)
        }
    }

    val q = query.trim()
    val shownAdjustments = remember(selectedCategory, q, allAdjustments) {
        if (selectedCategory == AdjustBrowserCategory.PLUGINS && q.isEmpty()) emptyList()
        else allAdjustments.filter { a ->
            val catOk = q.isNotEmpty() || selectedCategory == AdjustBrowserCategory.ALL || a.browserCategory() == selectedCategory
            val qOk = q.isEmpty() || a.label.contains(q, ignoreCase = true) ||
                a.shortDesc().contains(q, ignoreCase = true) ||
                a.browserCategory().title.contains(q, ignoreCase = true)
            catOk && qOk
        }
    }
    val shownPluginFilters = remember(selectedCategory, q, pluginFilters) {
        if (selectedCategory != AdjustBrowserCategory.PLUGINS && q.isEmpty()) emptyList()
        else pluginFilters.filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
    }
    val shownPluginActions = remember(selectedCategory, q, pluginActions) {
        if (selectedCategory != AdjustBrowserCategory.PLUGINS && q.isEmpty()) emptyList()
        else pluginActions.filter { q.isEmpty() || it.label.contains(q, ignoreCase = true) }
    }

            BoxWithConstraints(
                Modifier
                    .fillMaxWidth(0.90f)
                    .fillMaxHeight(0.86f)
                    .then(modalMod)
                    .rustModalGlassSurface(26.dp)
                    .takingItsPresses()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                val wide = maxWidth >= 620.dp
                Column(Modifier.fillMaxSize()) {
                    // Header
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Adjustments"), color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            for ((lbl, isAdjLayer) in listOf(tr("Layer") to false, tr("+ Adj Layer") to true)) {
                                val active = asAdjustmentLayer == isAdjLayer
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (active) accent else cardBg)
                                        .clickable { asAdjustmentLayer = isAdjLayer }
                                        .padding(horizontal = 13.dp, vertical = 7.dp),
                                ) {
                                    Text(lbl, color = if (active) Color.White else ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(cardBg)
                                    .clickable(onClick = onDismiss),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("✕", color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Compact horizontal category strip on narrow/portrait screens
                    if (!wide) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (cat in categories) {
                                val selected = cat == selectedCategory && q.isEmpty()
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) accent else cardBg)
                                        .clickable {
                                            selectedCategory = cat
                                            if (query.isNotEmpty()) query = ""
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text("${cat.title} (${countFor(cat)})", color = if (selected) Color.White else ink, fontSize = 12.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                                }
                            }
                        }
                    }

                    // Body: Left Category Sidebar + Right Search & Card Grid
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (wide) {
                            Column(
                                Modifier
                                    .width(196.dp)
                                    .fillMaxHeight()
                                    .clip(paneShape)
                                    .background(cardBg)
                                    .padding(vertical = 10.dp),
                            ) {
                                Text(tr("Categories"), color = subInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp, bottom = 6.dp))
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .kineticVerticalScroll(rememberScrollState())
                                        .padding(horizontal = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    for (cat in categories) {
                                        val selected = cat == selectedCategory && q.isEmpty()
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(40.dp)
                                                .clip(SmoothRoundedCornerShape(12.dp))
                                                .background(if (selected) accent else Color.Transparent)
                                                .clickable {
                                                    selectedCategory = cat
                                                    if (query.isNotEmpty()) query = ""
                                                }
                                                .padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                cat.title,
                                                color = if (selected) Color.White else ink,
                                                fontSize = 13.5.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                "${countFor(cat)}",
                                                color = if (selected) Color.White.copy(alpha = 0.82f) else subInk,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Right Column: Search + Responsive Card Grid
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(SmoothRoundedCornerShape(14.dp))
                                    .background(cardBg)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f)) {
                                    if (query.isEmpty()) {
                                        Text(tr("Search adjustments & effects..."), color = subInk, fontSize = 14.sp)
                                    }
                                    BasicTextField(
                                        value = query,
                                        onValueChange = { query = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = ink, fontSize = 14.sp),
                                        cursorBrush = SolidColor(accent),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (query.isNotEmpty()) {
                                    Text(
                                        "✕",
                                        color = subInk,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clickable { query = "" }.padding(start = 8.dp),
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            val gridScroll = rememberScrollState()
                            val cols = if (wide) 2 else 1
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .clip(paneShape)
                                    .background(cardBg)
                                    .kineticVerticalScroll(gridScroll)
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (shownAdjustments.isEmpty() && shownPluginFilters.isEmpty() && shownPluginActions.isEmpty()) {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                                        Text(tr("No matching adjustments"), color = subInk, fontSize = 14.sp)
                                    }
                                } else {
                                    for (chunk in shownAdjustments.chunked(cols)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            for (a in chunk) {
                                                val disabledForAdjLayer = asAdjustmentLayer && (a == Adjustment.LIQUIFY || a == Adjustment.CLONE)
                                                Row(
                                                    Modifier
                                                        .weight(1f)
                                                        .height(60.dp)
                                                        .clip(SmoothRoundedCornerShape(14.dp))
                                                        .background(tileBg)
                                                        .clickable { launchAdjustment(a) }
                                                        .padding(horizontal = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Box(
                                                        Modifier
                                                            .size(34.dp)
                                                            .clip(SmoothRoundedCornerShape(10.dp))
                                                            .background(accent.copy(alpha = if (isLight) 0.13f else 0.22f)),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(a.icon(), contentDescription = null, tint = accent, modifier = Modifier.requiredSize(22.dp))
                                                    }
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                        Text(a.label, color = ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        val sub = if (disabledForAdjLayer) tr("Applies directly to layer") else a.shortDesc()
                                                        if (sub.isNotEmpty()) {
                                                            Text(sub, color = subInk, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        }
                                                    }
                                                }
                                            }
                                            if (chunk.size < cols) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                    for (f in shownPluginFilters) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(54.dp)
                                                .clip(SmoothRoundedCornerShape(14.dp))
                                                .background(tileBg)
                                                .clickable { vm.startPluginFilter(f) }
                                                .padding(horizontal = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(f.name, color = ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                                            Text(tr("Plugin"), color = subInk, fontSize = 12.sp)
                                        }
                                    }
                                    for (act in shownPluginActions) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(54.dp)
                                                .clip(SmoothRoundedCornerShape(14.dp))
                                                .background(tileBg)
                                                .clickable { vm.runPluginAction(act.key) }
                                                .padding(horizontal = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(act.label, color = ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                                            Text(tr("Action"), color = subInk, fontSize = 12.sp)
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
