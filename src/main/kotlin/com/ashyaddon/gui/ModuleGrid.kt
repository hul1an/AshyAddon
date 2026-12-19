package com.ashyaddon.gui

import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.render.Corners

/** The page beside the category list: feature cards, or the themes and menu options on the settings page. */
class ModuleGrid(private val ui: AshyGui) {

    private var modules = emptyList<Module>()
    private var settingsPage = false
    private var emptyCopy = ""
    private var scrollTarget = 0f
    private var scroll = 0f
    private var contentHeight = 0f
    private var available = 0f
    private var columns = 2
    private var cardW = 0f
    private var cardsTop = 0f
    private var restart = true

    val size get() = modules.size
    val first get() = modules.firstOrNull()

    private val bandTop get() = ui.layout.contentTop - ui.layout.px(6f)

    /** [animate] brings the cards in one after another from the top of the page. */
    fun show(page: List<Module>, settings: Boolean, empty: String, animate: Boolean) {
        modules = page
        settingsPage = settings
        emptyCopy = empty
        scrollTarget = 0f
        if (animate) restart = true
    }

    private fun cardX(index: Int) = ui.layout.contentLeft + index % columns * (cardW + ui.layout.gridGap)
    private fun cardY(index: Int) = cardsTop + index / columns * (ui.layout.rowH + ui.layout.gridGap) - scroll
    private fun themeX(index: Int) = ui.layout.contentLeft + index % columns * (cardW + ui.layout.themeGap)
    private fun themeY(index: Int) = ui.layout.contentTop + index / columns * (ui.layout.themeCardH + ui.layout.themeGap) - scroll
    private fun editorY() = cardY(rowsOf(modules.size) * columns)
    private fun rowsOf(count: Int) = (count + columns - 1) / columns

    fun layout(available: Float) {
        val layout = ui.layout
        this.available = available
        columns = if (available < layout.px(420f)) 1 else 2
        cardW = (available - layout.gridGap * (columns - 1)) / columns
        val themesH = if (settingsPage) rowsOf(AshTheme.entries.size) * (layout.themeCardH + layout.themeGap) + layout.px(18f) else 0f
        cardsTop = layout.contentTop + themesH
        val cardRows = rowsOf(modules.size) + if (settingsPage) 1 else 0
        contentHeight = themesH + cardRows * (layout.rowH + layout.gridGap) - layout.gridGap
        val max = (contentHeight - (layout.contentBottom - layout.contentTop)).coerceAtLeast(0f)
        scrollTarget = scrollTarget.coerceIn(0f, max)
        scroll = ui.motions.slide("grid:scroll", scrollTarget, 200f, Ease.SOFT, scrollTarget).coerceIn(0f, max)
    }

    fun render(kicker: String, title: String, alpha: Float, mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val theme = ui.theme
        if (restart) {
            restart = false
            ui.motions.of("grid:enter").snap(0f)
        }
        val enter = ui.motions.slide("grid:enter", 1f, ENTER_MS, Ease.SOFT)
        Draw.faded(alpha) {
            Draw.faded(enter) {
                val x = layout.contentLeft + (1f - enter) * layout.px(11f)
                val top = layout.panelY + layout.workPadTop
                Draw.tracked(kicker.uppercase(), x, top, layout.kickerSize, theme.textMuted, layout.kickerTracking)
                Draw.text(title, x, top + layout.kickerSize + layout.kickerGap, layout.titleSize, theme.textBright)
            }
            val overY = if (mouseY >= bandTop && mouseY < layout.contentBottom) mouseY else -1f
            Draw.clip(layout.contentLeft - layout.px(8f), bandTop, available + layout.px(16f), layout.contentBottom - bandTop) {
                if (settingsPage) {
                    AshTheme.entries.forEachIndexed { i, entry -> renderTheme(entry, themeX(i), themeY(i), reveal(enter, i), mouseX, overY) }
                    renderEditorCard(reveal(enter, modules.size), mouseX, overY)
                }
                modules.forEachIndexed { i, module -> renderCard(module, cardX(i), cardY(i), reveal(enter, i), mouseX, overY) }
                if (modules.isEmpty()) Draw.text(emptyCopy, layout.contentLeft, layout.contentTop, layout.descSize, theme.textFaint)
            }
            Draw.faded(enter * 0.9f) {
                Draw.text(
                    Draw.fit("Left click toggles  ·  right click opens settings  ·  middle click binds a key", available, layout.descSize),
                    layout.contentLeft, layout.contentBottom + layout.px(9f), layout.descSize, theme.textFaint
                )
            }
            Paint.scrollThumb(
                layout.contentLeft + available + layout.px(11f), layout.contentTop, layout.px(3f), layout.contentBottom - layout.contentTop, contentHeight, scroll, theme.accent(0.3f)
            )
        }
    }

    private fun reveal(enter: Float, index: Int): Float {
        val delay = index.coerceAtMost(6) * 55f / ENTER_MS
        return ((enter - delay) / (1f - delay)).coerceIn(0f, 1f)
    }

    /** Draws a card's body and hands [content] its lifted y. */
    private inline fun card(
        key: String, x: Float, y: Float, w: Float, h: Float, radius: Float, active: Boolean, reveal: Float, mouseX: Float, mouseY: Float, content: (Float, Boolean) -> Unit
    ) {
        val layout = ui.layout
        val theme = ui.theme
        if (reveal <= 0f || y + h < bandTop || y > layout.contentBottom) return
        val hovered = Paint.inside(mouseX, mouseY, x, y, w, h)
        val lift = ui.motions.slide(key, hovered, 220f)
        val top = y - lift * layout.px(2f) + (1f - reveal) * layout.px(10f)
        Draw.faded(reveal) {
            Paint.cardShadow(layout, x, top, w, h, lift)
            Paint.box(
                layout, x, top, w, h, radius,
                if (active) theme.rowActive else AshTheme.blend(theme.row, theme.rowHover, lift),
                if (active) theme.rowBorderActive else AshTheme.blend(theme.rowBorder, theme.rowBorderHover, lift)
            )
            content(top, hovered)
        }
    }

    private fun renderCard(module: Module, x: Float, y: Float, reveal: Float, mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val theme = ui.theme
        val h = layout.rowH
        card("card:${module.name}", x, y, cardW, h, layout.rowRadius, ui.drawer.module === module, reveal, mouseX, mouseY) { top, _ ->
            val switchX = x + cardW - layout.rowPadX - layout.switchW
            val keyRight = switchX - layout.px(13f)
            var room = keyRight - x - layout.rowPadX
            val keybind = module.keybind
            val binding = ui.binding != null && ui.binding === keybind
            val key = if (binding) "Press a key…" else keybind?.value?.takeIf { it != InputConstants.UNKNOWN }?.displayName?.string
            if (key != null) {
                val keyRoom = Draw.width(key, layout.descSize) + layout.px(10f)
                if (room - keyRoom >= layout.px(56f)) {
                    Draw.textRight(key, keyRight, Draw.centredY(top, h, layout.descSize), layout.descSize, if (binding) theme.accent else theme.textFaint)
                    room -= keyRoom
                }
            }
            Draw.text(
                Draw.fit(module.label, room, layout.nameSize), x + layout.rowPadX, Draw.centredY(top, h, layout.nameSize),
                layout.nameSize, if (module.enabled) theme.textBright else theme.text
            )
            if (module === Menu) Paint.chevron(x + cardW - layout.rowPadX - layout.px(4f), top + h / 2, layout.px(8f), -90f, layout.line, theme.textMuted)
            else {
                val on = ui.motions.slide("card:${module.name}:on", module.enabled, 220f, initial = if (module.enabled) 1f else 0f)
                Paint.toggle(layout, theme, switchX, top + (h - layout.switchH) / 2, on)
            }
        }
    }

    private fun renderEditorCard(reveal: Float, mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val theme = ui.theme
        val x = layout.contentLeft
        val h = layout.rowH
        card("card:hud-editor", x, editorY(), available, h, layout.rowRadius, false, reveal, mouseX, mouseY) { top, hovered ->
            Draw.text("HUD Editor", x + layout.rowPadX, Draw.centredY(top, h, layout.nameSize), layout.nameSize, if (hovered) theme.textBright else theme.text)
            val chevronX = x + available - layout.rowPadX - layout.px(4f)
            Draw.textRight("Drag the widgets into place", chevronX - layout.px(12f), Draw.centredY(top, h, layout.descSize), layout.descSize, theme.textFaint)
            Paint.chevron(chevronX, top + h / 2, layout.px(8f), -90f, layout.line, if (hovered) theme.accent else theme.textMuted)
        }
    }

    private fun renderTheme(entry: AshTheme, x: Float, y: Float, reveal: Float, mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val theme = ui.theme
        val current = entry == Menu.theme
        card("theme:${entry.name}", x, y, cardW, layout.themeCardH, layout.themeRadius, current, reveal, mouseX, mouseY) { top, _ ->
            val inner = cardW - layout.themePad * 2
            val left = x + layout.themePad
            val band = inner / entry.swatches.size
            val r = layout.swatchRadius
            entry.swatches.forEachIndexed { i, colour ->
                val corners = when (i) {
                    0 -> Corners(r, 0f, 0f, r)
                    entry.swatches.lastIndex -> Corners(0f, r, r, 0f)
                    else -> Corners.NONE
                }
                Draw.rect(left + i * band, top + layout.themePad, band, layout.swatchH, colour, corners)
            }
            val nameY = top + layout.themePad + layout.swatchH + layout.px(13f)
            Draw.text(entry.label, left, nameY, layout.themeNameSize, if (current) theme.textBright else theme.text)
            Draw.text(Draw.fit(entry.note, inner, layout.themeNoteSize), left, nameY + layout.themeNameSize * 1.4f, layout.themeNoteSize, theme.textMuted)
        }
    }

    private fun inBand(mouseX: Float, mouseY: Float) = mouseY >= bandTop && mouseY < ui.layout.contentBottom && mouseX < ui.layout.contentLeft + available

    fun moduleAt(mouseX: Float, mouseY: Float): Module? =
        if (!inBand(mouseX, mouseY)) null
        else modules.filterIndexed { i, _ -> Paint.inside(mouseX, mouseY, cardX(i), cardY(i), cardW, ui.layout.rowH) }.firstOrNull()

    fun themeAt(mouseX: Float, mouseY: Float): AshTheme? =
        if (!settingsPage || !inBand(mouseX, mouseY)) null
        else AshTheme.entries.firstOrNull { Paint.inside(mouseX, mouseY, themeX(it.ordinal), themeY(it.ordinal), cardW, ui.layout.themeCardH) }

    fun hudEditorAt(mouseX: Float, mouseY: Float) =
        settingsPage && inBand(mouseX, mouseY) && Paint.inside(mouseX, mouseY, ui.layout.contentLeft, editorY(), available, ui.layout.rowH)

    fun scrolled(amount: Float) {
        scrollTarget -= amount * ui.layout.px(64f)
    }

    private companion object {
        const val ENTER_MS = 570f
    }
}
