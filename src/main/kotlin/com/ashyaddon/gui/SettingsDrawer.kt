package com.ashyaddon.gui

import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.RenderableSetting
import com.odtheking.odin.clickgui.settings.impl.MapSetting
import com.odtheking.odin.clickgui.settings.Setting
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.render.Corners

/** A feature's settings, sliding in over the right side of the panel. */
class SettingsDrawer(private val ui: AshyGui) {

    private class Row(val setting: Setting<*>, val y: Float, val height: Float, val reveal: Float)

    val rows = SettingRows(ui)

    var module: Module? = null
        private set
    private var shown: Module? = null
    private var laidOut = emptyList<Row>()
    private var contentHeight = 0f
    private var scrollTarget = 0f
    private var scroll = 0f

    val slide get() = ui.motions.slide("drawer:slide", module != null, 460f)

    private val left get() = ui.layout.panelRight - ui.layout.drawerW * ui.motions.of("drawer:slide").value
    private val innerW get() = ui.layout.drawerW - ui.layout.drawerPadX * 2
    private val chipY get() = ui.layout.panelY + ui.layout.drawerPadY

    fun key(setting: Setting<*>) = "row:${shown?.name}/${setting.name}"

    fun toggle(target: Module) {
        if (module === target) return close()
        if (shown !== target) {
            scroll = 0f
            scrollTarget = 0f
        }
        module = target
        shown = target
    }

    fun close() {
        module = null
        rows.released()
    }

    fun reset() {
        close()
        shown = null
    }

    private fun visible(setting: Setting<*>) = if (setting is RenderableSetting) setting.isVisible else setting !is MapSetting<*, *, *>

    // a row another setting hides folds away instead of vanishing
    private fun layout(target: Module) {
        var y = 0f
        laidOut = target.settings.values.mapNotNull { setting ->
            val on = visible(setting)
            val reveal = ui.motions.slide("${key(setting)}:fold", on, 300f, initial = if (on) 1f else 0f)
            if (reveal <= 0.002f) return@mapNotNull null
            val height = rows.height(setting)
            Row(setting, y, height, reveal).also { y += height * reveal }
        }
        contentHeight = y
        val max = (contentHeight - viewHeight(target)).coerceAtLeast(0f)
        scrollTarget = scrollTarget.coerceIn(0f, max)
        scroll = ui.motions.slide("drawer:scroll", scrollTarget, 200f, Ease.SOFT, scrollTarget).coerceIn(0f, max)
    }

    private fun description(target: Module) = Draw.wrap(target.description, innerW, ui.layout.descSize, 4)

    private fun descriptionY() = with(ui.layout) { chipY + kickerSize + kickerGap + drawerTitleSize * 1.2f + copyGapTop }

    private fun rowsTop(target: Module) = with(ui.layout) { descriptionY() + (description(target).size * copyLine).coerceAtLeast(px(44f)) + copyGapBottom }

    private fun viewHeight(target: Module) = ui.layout.panelBottom - ui.layout.drawerPadY - rowsTop(target)

    private fun chipW(text: String) = (Draw.width(text, ui.layout.fieldSize) + ui.layout.px(20f)).coerceAtLeast(ui.layout.px(52f))

    private fun changed(target: Module) = target.settings.values.any { visible(it) && !it.isDefault() }

    fun render(mouseX: Float, mouseY: Float) {
        val open = slide
        val target = shown ?: return
        if (open <= 0.002f) return
        layout(target)
        val layout = ui.layout
        val theme = ui.theme
        val x = left
        Draw.layer()
        Draw.clip(layout.workX, layout.panelY, layout.workW, layout.panelH) {
            Draw.faded(open * 1.6f) {
                Draw.shadow(x, layout.panelY, layout.drawerW, layout.panelH, layout.px(24f), 0f)
                Draw.rect(x, layout.panelY, layout.drawerW, layout.panelH, theme.drawer, Corners(0f, layout.panelRadius, layout.panelRadius, 0f))
                Paint.hairlineV(x, layout.panelY, layout.panelH, theme.drawerBorder)

                val inner = x + layout.drawerPadX
                val closeW = chipW(CLOSE)
                val closeX = inner + innerW - closeW
                val resetW = chipW(RESET)
                val resetX = closeX - resetW - layout.px(6f)
                Paint.button(layout, theme, CLOSE, closeX, chipY, closeW, layout.chipH, Paint.inside(mouseX, mouseY, closeX, chipY, closeW, layout.chipH), theme.textMuted)
                val resettable = changed(target)
                Paint.button(
                    layout, theme, RESET, resetX, chipY, resetW, layout.chipH,
                    resettable && Paint.inside(mouseX, mouseY, resetX, chipY, resetW, layout.chipH), if (resettable) theme.textMuted else theme.textFaint
                )
                Draw.tracked("FEATURE SETTINGS", inner, chipY, layout.kickerSize, theme.textMuted, layout.kickerTracking)
                Draw.text(
                    Draw.fit(target.label, resetX - inner - layout.px(8f), layout.drawerTitleSize),
                    inner, chipY + layout.kickerSize + layout.kickerGap, layout.drawerTitleSize, theme.textBright
                )
                description(target).forEachIndexed { i, line -> Draw.text(line, inner, descriptionY() + i * layout.copyLine, layout.descSize, theme.textMuted) }
                renderRows(target, inner, mouseX, mouseY)
            }
        }
    }

    private fun renderRows(target: Module, x: Float, mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val top = rowsTop(target)
        val view = viewHeight(target)
        val gutter = layout.px(6f)
        // rows scrolled past the edge don't light up under the mouse
        val overY = if (mouseY >= top && mouseY < top + view) mouseY else -1f
        Draw.clip(x - gutter, top, innerW + gutter * 2, view) {
            laidOut.forEachIndexed { i, row ->
                val y = top + row.y - scroll
                val allotted = row.height * row.reveal
                if (y + allotted < top || y > top + view) return@forEachIndexed
                if (i > 0) Paint.hairline(x, y, innerW, ui.theme.hairline)
                Draw.clip(x - gutter, y, innerW + gutter * 2, allotted) {
                    Draw.faded(row.reveal) {
                        val rowY = y + allotted - row.height
                        if (Menu.changedDots && !row.setting.isDefault()) {
                            Draw.circle(x - layout.px(4f), rows.labelCentre(row.setting, rowY), layout.px(1.6f), ui.theme.accent(0.75f))
                        }
                        rows.render(row.setting, x, rowY, innerW, mouseX, overY)
                    }
                }
            }
        }
        Paint.scrollThumb(x + innerW + layout.px(9f), top, layout.px(3f), view, contentHeight, scroll, ui.theme.accent(0.3f))
    }

    fun contains(mouseX: Float, mouseY: Float) = module != null && with(ui.layout) { Paint.inside(mouseX, mouseY, left, panelY, drawerW, panelH) }

    private fun rowAt(target: Module, mouseY: Float): Row? {
        val at = mouseY - rowsTop(target)
        if (at < 0 || at > viewHeight(target)) return null
        return laidOut.firstOrNull { at + scroll >= it.y && at + scroll < it.y + it.height * it.reveal }
    }

    fun settingAt(mouseX: Float, mouseY: Float): Setting<*>? = module?.takeIf { contains(mouseX, mouseY) }?.let { rowAt(it, mouseY)?.setting }

    fun click(mouseX: Float, mouseY: Float, button: Int) {
        val target = module ?: return
        ui.text.blur()
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return
        val x = left + ui.layout.drawerPadX
        val closeX = x + innerW - chipW(CLOSE)
        val resetW = chipW(RESET)
        if (Paint.inside(mouseX, mouseY, closeX, chipY, chipW(CLOSE), ui.layout.chipH)) return close()
        if (Paint.inside(mouseX, mouseY, closeX - resetW - ui.layout.px(6f), chipY, resetW, ui.layout.chipH)) {
            return target.settings.values.filter(::visible).forEach { it.reset() }
        }
        val row = rowAt(target, mouseY) ?: return
        rows.click(row.setting, x, rowsTop(target) + row.y - scroll + row.height * (row.reveal - 1f), innerW, mouseX, mouseY)
    }

    fun scrolled(amount: Float) {
        scrollTarget -= amount * ui.layout.px(58f)
    }

    /** Scrolls a search's matching setting into view. */
    fun scrollTo(setting: Setting<*>) {
        val target = module ?: return
        layout(target)
        val row = laidOut.firstOrNull { it.setting === setting } ?: return
        scrollTarget = row.y - viewHeight(target) * 0.33f
    }

    private companion object {
        const val CLOSE = "Close"
        const val RESET = "Reset"
    }
}
