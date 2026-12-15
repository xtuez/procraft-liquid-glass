package io.github.artcraftandroid.procraft.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Interface colours and sizes. Sizes in dp equal the measured points. */
object Pc {
    /** The light interface (Prefs) is on: panels and bars go light grey with dark text. */
    var light by mutableStateOf(false)

    /** Liquid glass is disabled: panels and bars become solid. */
    var disableLiquidGlass by mutableStateOf(false)

    /** A colour for the interface as it is now: [dark], or [light] when the light interface is on. */
    private fun pick(dark: Long, light: Long) = Color(if (this.light) light else dark)

    val Panel: Color get() = if (disableLiquidGlass) pick(0xFF212121, 0xFFE6E6E6) else pick(0xF7262626, 0xF7E6E6E6)
    val Row: Color get() = pick(0xFF303030, 0xFFD8D8D8)
    val RowSelected = Color(0xFF0076FD)
    val Accent = Color(0xFF0076FD)
    val Text: Color get() = pick(0xFFFFFFFF, 0xFF222222)
    val TextDim: Color get() = pick(0xCCFFFFFF, 0x99000000)
    val Disabled: Color get() = pick(0x66FFFFFF, 0x4D000000)
    val Divider: Color get() = pick(0x26FFFFFF, 0x1F000000)
    val Surround = Color(0xFF000000)

    // Top Bar (solid saat disableLiquidGlass aktif, tetap punya drop shadow)
    val Bar: Color get() = if (disableLiquidGlass) pick(0xFF1C1C1C, 0xFFE8E8E8) else pick(0x4D000000, 0x24FFFFFF)
    val BarText: Color get() = pick(0xFFFFFFFF, 0xFF3B3B3B)
    val BarGlyph: Color get() = pick(0xFFFFFFFF, 0xFF373737)
    val BarGlyphSelected = Color(0xFF0076FD)
    val ActionDisc: Color get() = pick(0xFF141414, 0xFFEDEDED)
    val ActionGlyph: Color get() = pick(0xFFFFFFFF, 0xFF646464)
    val ColorRing: Color get() = pick(0xFFFFFFFF, 0xFF696969)
    val BarHeight = 44.dp
    val BarMargin = 40.dp
    val BarButtonWidth = 44.dp
    val BarButtonHeight = 38.dp
    val GalleryWidth = 58.dp
    val ActionDiscSize = 32.dp
    val ColorDot = 31.dp

    // Popover Panels (Actions, Adjustments, Layers, Colors, Brushes) -> WAJIB SOLID saat disableLiquidGlass == true
    val PopoverFill: Color get() = if (disableLiquidGlass) pick(0xFF212121, 0xFFE6E6E6) else pick(0x45000000, 0x22FFFFFF)
    val PopoverFrost: Color get() = if (disableLiquidGlass) pick(0xFF212121, 0xFFE6E6E6) else pick(0x45000000, 0x22FFFFFF)
    val GalleryPopover: Color get() = pick(0xFF212121, 0xFFE6E6E6)
    // Pertahankan drop shadow di sekitar panel solid
    val PopoverShadow: Color get() = if (disableLiquidGlass) pick(0x52000000, 0x2C000000) else pick(0x38000000, 0x24000000)
    val PopoverShadowRadius = 51.dp
    val PopoverCorner = 35.dp
    val PopoverGap = 12.dp
    val ArrowHeight = 0.dp
    val ArrowShift = 0.dp
    val PanelTitle: Color get() = pick(0xFFFFFFFF, 0xFF393939)
    val PanelGlyph: Color get() = pick(0xFFFFFFFF, 0xFF393939)
    val ChevronDisc: Color get() = pick(0xFF4C4C4C, 0xFFCFCFCF)
    val ChevronGlyph: Color get() = pick(0xFFFFFFFF, 0xFFE6E6E6)
    // Konten di dalam panel solid
    val LayerRow: Color get() = if (disableLiquidGlass) pick(0xFF2C2C2C, 0xFFFFFFFF) else pick(0xB81E1E1E, 0xA6FFFFFF)
    val BackgroundRow: Color get() = if (disableLiquidGlass) pick(0xFF2C2C2C, 0xFFD8D8D8) else pick(0xB81E1E1E, 0xA6D8D8D8)
    val CheckFill: Color get() = pick(0xFFFFFFFF, 0xFF575757)
    val ThumbBackground: Color get() = pick(0xFF4F4F4F, 0xFFC8C8C8)
    /** A text layer's glyph on its thumbnail. */
    val TextLayerGlyph: Color get() = pick(0xFFFFFFFF, 0xFF000000)
    val SetColumn: Color get() = if (disableLiquidGlass) pick(0xFF212121, 0xFFE6E6E6) else pick(0x00000000, 0x00000000)
    val SetCell: Color get() = if (disableLiquidGlass) pick(0xFF2C2C2C, 0xFFD8D8D8) else pick(0xB81E1E1E, 0xA6E0E0E0)
    val BrushColumn: Color get() = if (disableLiquidGlass) pick(0xFF1A1A1A, 0xFFDCDCDC) else pick(0x00000000, 0x00000000)
    val Grabber: Color get() = pick(0xB3FFFFFF, 0xFFB0B0B0)
    val SwatchEdge: Color get() = pick(0xFF5A5A5A, 0xFFC0C0C0)
    val SaturationGrey = Color(0xFF7F7F7F)
    val ClearText: Color get() = pick(0xFFFFFFFF, 0xFF4A4A4A)
    val EmptySwatch: Color get() = pick(0xFF2A2A2A, 0xFFD9D9D9)
    val ValueGroup: Color get() = pick(0xFF434343, 0xFFD5D5D5)
    val HexRow: Color get() = pick(0xFF414141, 0xFFD8D8D8)
    val HexField: Color get() = pick(0xFF4B4B4B, 0xFFCFCFCF)
    val MenuFill: Color get() = pick(0xFF5A5C5B, 0xFFF0F0F0)
    /** A menu's words: white, black on the light interface's menus. */
    val MenuInk: Color get() = pick(0xFFFFFFFF, 0xFF000000)
    /** The small frosted menus: over the canvas what is behind shows through, blurred. */
    val GlassMenu: Color get() = if (disableLiquidGlass) pick(0xFF2C2C2C, 0xFFEBEBEB) else pick(0xCC1A1A1A, 0xA6EBEBEB)
    /** A small menu over a panel: the panel can't show through blurred, so it is nearly solid, grey. */
    val GlassMenuOverPanel: Color get() = if (disableLiquidGlass) pick(0xFF2C2C2C, 0xFFEBEBEB) else pick(0xCC1A1A1A, 0xA6EBEBEB)
    val GlassMenuEdge: Color get() = if (disableLiquidGlass) pick(0xFF3E3E3E, 0xFFD0D0D0) else pick(0x4DFFFFFF, 0x33000000)
    val RadioRing: Color get() = pick(0xFFFFFFFF, 0xFFB0B0B0)
    val MenuDanger: Color get() = pick(0xFFE84F51, 0xFFD93A3D)
    val MenuLine: Color get() = pick(0x33FFFFFF, 0x26000000)
    val MenuDisabled: Color get() = pick(0x66FFFFFF, 0x66000000)
    val SliderRest: Color get() = pick(0xFF5A5A5A, 0xFFBEBEBE)
    val EmptySlot: Color get() = pick(0xFF555555, 0xFFC8C8C8)
    val ActionsGroup: Color get() = if (disableLiquidGlass) pick(0xFF2C2C2C, 0xFFD8D8D8) else pick(0xB81E1E1E, 0xA6E0E0E0)
    val ActionsSeparator: Color get() = if (disableLiquidGlass) pick(0xFF3A3A3A, 0xFFC8C8C8) else pick(0x1AFFFFFF, 0x0DFFFFFF)
    /** An Actions row's text: dimmer than the panel's title (#a8a8a8 against #c7c7c7). */
    val ActionsRow: Color get() = pick(0xFFFFFFFF, 0xFF393939)
    val ActionsDisabled: Color get() = pick(0xFF7A7A7A, 0xFFABABAB)
    val TabIdle: Color get() = pick(0xFFFFFFFF, 0xFF404040)
    val SwitchOff: Color get() = pick(0xFF747377, 0xFFA9A8AC)
    val MessageBar: Color get() = pick(0xFF606060, 0xFFD0D0D0)
    val MessageText: Color get() = pick(0xFFFFFFFF, 0xFF3B3B3B)
    val LoupeEdge = Color(0xFF808080)
    val SlideLabel: Color get() = pick(0xFFFFFFFF, 0xFF3D3D3D)
    val SlideValue: Color get() = pick(0xFFFFFFFF, 0xFF3D3D3D)
    val SlideTrack: Color get() = pick(0xFF414141, 0xFFBEBEBE)
    val SwitchFixed: Color get() = pick(0xFF404040, 0xFFD2D2D2)
    val SwitchFixedKnob: Color get() = pick(0xFF525252, 0xFFE9E9E9)

    /** The centre of tool button [index] (0 is the colour button, counting leftwards), from the bar's right edge. */
    fun toolCentreFromRight(index: Int, barWidth: Dp): Dp {
        val fit = barFit(barWidth)
        return fit.margin + fit.button / 2 + (fit.button + fit.toolGap) * index
    }

    /** The centre of action button [index] (0 is actions, counting rightwards), from the bar's left edge. */
    fun actionCentre(index: Int, barWidth: Dp): Dp {
        val fit = barFit(barWidth)
        return fit.margin + GalleryWidth + fit.actionGap + fit.button / 2 + (fit.button + fit.actionGap) * index
    }

    // the gallery; light, near white with dark grey inks and a frosted white capsule
    val GalleryBackground: Color get() = pick(0xFF000000, 0xFFF0F0F0)
    val GalleryTitle: Color get() = pick(0xFFF0F0F0, 0xFF3C3C3C)
    val GalleryText: Color get() = pick(0xFFAAAAAA, 0xFF595959)
    val GallerySize: Color get() = pick(0xFF666666, 0xFF6A6A6A)
    val Capsule: Color get() = if (disableLiquidGlass) pick(0xFF1C1C1C, 0xFFF7F7F7) else pick(0xFF1C1C1C, 0xF0F7F7F7)
    val CapsuleEdge: Color get() = if (disableLiquidGlass) pick(0xFF323232, 0xFFD5D5D5) else pick(0xFF393939, 0x0F000000)
    val LightPanel = Color(0xFFD5D5D5)
    val LightText = Color(0xFF393939)
    val LightRowStrong = Color(0xFFE1E1E1)
    val LightRow = Color(0xFFDEDEDE)
    val LightSeparator = Color(0xFFD2D2D2)
    val LightChip = Color(0xFFD6D6D6)

    // Side Bar (solid saat disableLiquidGlass aktif, tanpa glass rim)
    val SideBar: Color get() = if (disableLiquidGlass) pick(0xFF1C1C1C, 0xFFE8E8E8) else pick(0x4D000000, 0x24FFFFFF)
    val SliderTrack: Color get() = if (disableLiquidGlass) pick(0xFF3A3A3A, 0xFFD0D0D0) else pick(0x40000000, 0x35FFFFFF)
    val SliderRim: Color get() = if (disableLiquidGlass) Color.Transparent else pick(0x26FFFFFF, 0x35FFFFFF)
    val SliderRimWidth = 0.8.dp
    val SliderThumb: Color get() = pick(0xFFFFFFFF, 0xFFF8F8F8)
    val SideGlyph: Color get() = pick(0xFFFFFFFF, 0xFF646464)
    val SideGlyphDisabled: Color get() = pick(0x4DFFFFFF, 0x33000000)
    val SideBarWidth = 51.dp
    val SideBarHeight = 519.dp
    val SideBarCorner = 20.dp
    /** Where the side bar's centre sits, as a fraction of the screen height. */
    const val SIDE_BAR_CENTRE = 0.5234f
    /** Left under the side bar in a window too short for its measured tracks, and how short they go. */
    private val ShortSideBarFoot = 17.dp
    private val ShortestTrack = 44.dp
    val SliderWidth = 40.dp
    val SliderHeight = 170.dp
    val SliderCorner = 13.dp
    val ThumbWidth = 32.dp
    val ThumbHeight = 18.dp
    val ThumbInset = 4.dp
    val ModifySize = 22.5.dp
    val ModifyStroke = 2.4.dp
    val ModifyCorner = 6.dp

    /**
     * The gaps between the tool buttons and between the action buttons for a bar [width] wide:
     * the room left after both margins picks one of five steps.
     */
    private fun barGaps(width: Dp): Pair<Dp, Dp> {
        val room = width - BarMargin * 2
        return when {
            room < 435.dp -> 2.dp to 4.dp
            room < 530.dp -> 8.dp to 14.dp
            room < 625.dp -> 26.dp to 14.dp
            room < 730.dp -> 8.dp to 14.dp
            else -> 26.dp to 14.dp
        }
    }

    /** The top bar's spacing: its margins, the gaps between its tool and action buttons, and how wide those are. */
    data class BarFit(val margin: Dp, val toolGap: Dp, val actionGap: Dp, val button: Dp) {
        /** The width it takes for the bar's two ends not to meet: Gallery and four actions, six tools. */
        val needs: Dp get() = margin * 2 + GalleryWidth + (button + actionGap) * 5 + button * 7 + toolGap * 6
    }

    /** Tighter and tighter, for windows too narrow for the measured steps. */
    private val NarrowBars = listOf(
        BarFit(BarMargin, 8.dp, 14.dp, BarButtonWidth),
        BarFit(BarMargin, 2.dp, 4.dp, BarButtonWidth),
        BarFit(16.dp, 2.dp, 4.dp, BarButtonWidth),
        BarFit(8.dp, 0.dp, 0.dp, BarButtonWidth),
        BarFit(8.dp, 0.dp, 0.dp, 36.dp),
        BarFit(4.dp, 0.dp, 0.dp, 32.dp),
    )

    /**
     * The spacing of a top bar [width] wide: the measured step for that width, or where its two
     * ends would run into each other (a narrow window, as in split screen) the first of
     * [NarrowBars] that keeps them apart.
     */
    fun barFit(width: Dp): BarFit {
        val (tool, action) = barGaps(width)
        val measured = BarFit(BarMargin, tool, action, BarButtonWidth)
        return if (measured.needs <= width) measured else NarrowBars.firstOrNull { it.needs <= width } ?: NarrowBars.last()
    }

    /** Where the side bar goes: its top, and how long each of its two tracks is. */
    data class SideBarFit(val top: Dp, val track: Dp)

    /**
     * The side bar in a window [height] tall: at [SIDE_BAR_CENTRE] with its measured tracks wherever
     * that clears the top bar; in a shorter window (split screen) just under the top bar, its tracks
     * giving up what it is short of, so that all of it can be reached.
     */
    fun sideBarFit(height: Dp): SideBarFit {
        val top = height * SIDE_BAR_CENTRE - SideBarHeight / 2
        if (top >= BarHeight) return SideBarFit(top, SliderHeight)
        val rest = SideBarHeight - SliderHeight * 2
        return SideBarFit(BarHeight, ((height - BarHeight - ShortSideBarFoot - rest) / 2).coerceIn(ShortestTrack, SliderHeight))
    }
}

/**
 * The open canvas's colour space: its colours (0xRRGGBB values) are Display P3 numbers or sRGB
 * ones. The window is in wide colour, so P3 colours show as they are.
 */
object CanvasSpace {
    var p3 by mutableStateOf(false)
        private set

    /**
     * How the canvas shows a colour of its own, when not as its numbers say: as a CMYK canvas's
     * press prints it, or an imported profile's colour in Display P3.
     */
    private var shown by mutableStateOf<((Int) -> Int)?>(null)
    private val seen = HashMap<Int, Int>()
    private val displayP3 by lazy { android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3) }

    /** The canvas's colours are Display P3 numbers (else sRGB), shown through [shown] if given. */
    fun set(p3: Boolean, shown: ((Int) -> Int)? = null) {
        seen.clear()
        this.p3 = p3
        this.shown = shown
    }

    /** A canvas colour, in the canvas's space. */
    fun color(rgb: Int): Color {
        val f = shown
        val c = if (f == null) rgb else seen.getOrPut(rgb) { f(rgb) }
        return if (p3) {
            Color(((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f, 1f, androidx.compose.ui.graphics.colorspace.ColorSpaces.DisplayP3)
        } else {
            Color(0xFF000000 or c.toLong())
        }
    }

    /** [bitmap], of the canvas's colours, marked with the canvas's space. */
    fun tag(bitmap: android.graphics.Bitmap): android.graphics.Bitmap {
        if (p3) bitmap.setColorSpace(displayP3)
        return bitmap
    }
}
