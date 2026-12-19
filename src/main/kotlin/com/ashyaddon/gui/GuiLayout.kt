package com.ashyaddon.gui

import kotlin.math.min
import kotlin.math.roundToInt

/** Sizes for one frame. The numbers are Ashfall's, for a 1920x1080 window at 100% before [BASELINE]. */
class GuiLayout(val width: Float, val height: Float, scalePercent: Float) {
    val unit: Float

    init {
        val scaled = min(width / 1920f, height / 1080f) * BASELINE * (scalePercent / 100f)
        // always leaves a margin between the panel and the window
        unit = minOf(scaled, (width - MARGIN * 2 * scaled) / PANEL_W, (height - MARGIN * 2 * scaled) / PANEL_H).coerceAtLeast(0.05f)
    }

    fun px(reference: Float) = reference * unit

    private fun text(reference: Float) = (reference * unit).roundToInt().coerceAtLeast(MIN_TEXT).toFloat()

    val line = unit.coerceAtLeast(1f)

    val panelW = px(PANEL_W)
    val panelH = px(PANEL_H)
    val panelX = ((width - panelW) / 2).roundToInt().toFloat()
    val panelY = ((height - panelH) / 2).roundToInt().toFloat()
    val panelRight = panelX + panelW
    val panelBottom = panelY + panelH
    val panelRadius = px(12f)

    val railW = px(208f)
    val railPadX = px(13f)
    val railTop = px(17f)
    val railBottom = px(13f)
    val brandH = px(54f)
    val logoSize = px(31f)
    val wordSize = text(14f)
    val catH = px(38f)
    val catGap = px(2f)
    val catRadius = px(7f)
    val catPadX = px(12f)
    val catSize = text(12f)
    val indicatorW = px(2f)
    val indicatorInset = px(10f)
    val subH = px(31f)
    val subRadius = px(6f)
    val subIndent = px(23f)
    val subSize = text(11f)
    val settingsSlotGap = px(11f)

    val workX = panelX + railW
    val workW = panelW - railW
    val workPadTop = px(27f)
    val workPadBottom = px(30f)
    val kickerSize = text(10f)
    val kickerTracking = kickerSize * 0.14f
    val kickerGap = px(7f)
    val titleSize = text(24f)
    val contentLeft = workX + px(29f)
    val contentWidth = workW - px(58f)
    val contentTop = panelY + workPadTop + px(68f)
    val contentBottom = panelBottom - workPadBottom

    val gridGap = px(10f)
    val rowH = px(62f)
    val rowRadius = px(8f)
    val rowPadX = px(18f)
    val nameSize = text(13f)
    val descSize = text(11f)
    val switchW = px(38f)
    val switchH = px(22f)

    val drawerW = px(310f)
    val drawerPadX = px(24f)
    val drawerPadY = px(27f)
    val drawerTitleSize = text(18f)
    val chipH = px(32f)
    val copyGapTop = px(14f)
    val copyGapBottom = px(23f)
    val copyLine = descSize * 1.5f
    val settingPadY = px(15f)
    val labelSize = text(11f)
    val fieldH = px(35f)
    val fieldRadius = px(6f)
    val fieldSize = text(11f)
    val optionH = px(34f)
    val menuRadius = px(8f)

    val themeCardH = px(127f)
    val themeGap = px(11f)
    val themePad = px(15f)
    val themeRadius = px(9f)
    val swatchH = px(47f)
    val swatchRadius = px(6f)
    val themeNameSize = text(12f)
    val themeNoteSize = text(11f)

    val tipMaxW = px(264f)
    val tipPadX = px(12f)
    val tipPadY = px(9f)
    val tipRadius = px(7f)
    val tipSize = text(11f)
    val tipLine = tipSize * 1.5f

    private companion object {
        const val PANEL_W = 1110f
        const val PANEL_H = 640f
        const val MARGIN = 18f
        const val BASELINE = 1.3f
        const val MIN_TEXT = 9
    }
}
