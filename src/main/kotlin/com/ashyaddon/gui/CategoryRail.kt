package com.ashyaddon.gui

import com.ashyaddon.Categories
import com.odtheking.odin.features.Category
import com.odtheking.odin.utils.render.Corners
import com.odtheking.odin.utils.render.RoundedRectRenderer
import net.minecraft.resources.Identifier

enum class GuiCategory(val label: String, vararg val sections: Category) {
    COMBAT("Combat", Categories.COMBAT),
    MOVEMENT("Movement", Categories.MOVEMENT),
    SKYBLOCK("SkyBlock", Categories.ASHY_DUNGEON, Category.BOSS, Categories.SLAYER, Categories.RIFT, Category.SKYBLOCK),
    RAVENGUARD("Ravenguard", Categories.RAVENGUARD),
    RENDER("Render", Category.RENDER),
    MACROS("Macros", Categories.MACROS),
    MISC("Misc", Categories.MISC);

    val sectioned = sections.size > 1

    companion object {
        fun sectionLabel(section: Category) = if (section === Category.SKYBLOCK) "General" else section.name
    }
}

/** Where the menu is: a category, the section open inside SkyBlock, or the settings page. */
data class Page(val category: GuiCategory, val section: Category, val settings: Boolean = false) {
    val shown: Category get() = if (category.sectioned) section else category.sections.first()
}

/** The category list down the left side. */
class CategoryRail(private val ui: AshyGui) {

    private var open = 0f
    private var scrollTarget = 0f
    private var scroll = 0f
    private var overflow = 0f

    private val entryX get() = ui.layout.railPadX + ui.layout.panelX
    private val entryW get() = ui.layout.railW - ui.layout.railPadX * 2
    private val settingsY get() = with(ui.layout) { panelBottom - railBottom - catH }
    private val listTop get() = with(ui.layout) { panelY + railTop + brandH + px(8f) }
    private val listBottom get() = with(ui.layout) { settingsY - settingsSlotGap - px(2f) }
    private val sections = GuiCategory.SKYBLOCK.sections
    private val sectionsFull get() = sections.size * ui.layout.subH + ui.layout.px(6f)
    private val sectionsTop get() = categoryY(GuiCategory.SKYBLOCK) + ui.layout.catH + ui.layout.catGap

    private fun categoryY(entry: GuiCategory): Float {
        val below = if (entry > GuiCategory.SKYBLOCK) sectionsFull * open else 0f
        return listTop - scroll + entry.ordinal * (ui.layout.catH + ui.layout.catGap) + below
    }

    // the sections slide down from behind the SkyBlock row
    private fun sectionY(index: Int) = sectionsTop + ui.layout.px(3f) + index * ui.layout.subH - (1f - open) * sectionsFull / 2

    fun layout() {
        val layout = ui.layout
        open = ui.motions.slide("rail:sections", !ui.page.settings && ui.page.category == GuiCategory.SKYBLOCK, 340f)
        val height = GuiCategory.entries.size * (layout.catH + layout.catGap) + sectionsFull * open
        overflow = (height - (listBottom - listTop)).coerceAtLeast(0f)
        scrollTarget = scrollTarget.coerceIn(0f, overflow)
        scroll = ui.motions.slide("rail:scroll", scrollTarget, 220f, initial = scrollTarget).coerceIn(0f, overflow)
    }

    fun render(mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val theme = ui.theme
        val page = ui.page
        Draw.rect(layout.panelX, layout.panelY, layout.railW, layout.panelH, theme.rail, Corners(layout.panelRadius, 0f, 0f, layout.panelRadius))
        Paint.hairlineV(layout.workX - 1f, layout.panelY, layout.panelH, theme.railDivider)
        renderBrand()

        val overY = if (mouseY >= listTop && mouseY < listBottom) mouseY else -1f
        Draw.clip(layout.panelX, listTop, layout.railW, listBottom - listTop) {
            val target = categoryY(page.category)
            val gliderY = ui.motions.slide("rail:glider", target, 400f, initial = target)
            Draw.faded(ui.motions.slide("rail:gliderFade", !page.settings, 200f, initial = 1f)) { marker(gliderY) }
            for (entry in GuiCategory.entries) {
                val y = categoryY(entry)
                val current = !page.settings && entry == page.category
                val hovered = Paint.inside(mouseX, overY, entryX, y, entryW, layout.catH)
                val slide = ui.motions.slide("rail:hover:${entry.name}", hovered && !current, 200f)
                if (hovered && !current) Draw.round(entryX, y, entryW, layout.catH, layout.catRadius, theme.hoverWash)
                label(entry.label, y, slide * layout.px(2f), current, hovered)
                if (entry.sectioned) {
                    Paint.chevron(
                        entryX + entryW - layout.px(14f), y + layout.catH / 2, layout.px(7f), -90f + open * 90f, layout.line, if (current) theme.textHover else theme.textIdle
                    )
                }
            }
            if (open > 0.002f) renderSections(mouseX, overY)
        }
        renderScrollFades()

        Paint.hairline(entryX, settingsY - layout.settingsSlotGap, entryW, theme.hairline)
        val hovered = Paint.inside(mouseX, mouseY, entryX, settingsY, entryW, layout.catH)
        if (page.settings) marker(settingsY) else if (hovered) Draw.round(entryX, settingsY, entryW, layout.catH, layout.catRadius, theme.hoverWash)
        label("Settings", settingsY, 0f, page.settings, hovered)
    }

    private fun marker(y: Float) {
        val layout = ui.layout
        Draw.round(entryX, y, entryW, layout.catH, layout.catRadius, ui.theme.glider)
        Paint.indicator(layout, ui.theme, entryX - layout.px(6f), y + layout.indicatorInset, layout.catH - layout.indicatorInset * 2)
    }

    private fun label(text: String, y: Float, shift: Float, current: Boolean, hovered: Boolean) {
        val layout = ui.layout
        Draw.text(text, entryX + layout.catPadX + shift, Draw.centredY(y, layout.catH, layout.catSize), layout.catSize, ink(current, hovered))
    }

    private fun ink(current: Boolean, hovered: Boolean) = if (current) ui.theme.textBright else if (hovered) ui.theme.textHover else ui.theme.textIdle

    private fun renderBrand() {
        val layout = ui.layout
        val size = layout.logoSize
        val x = entryX + layout.px(9f)
        val top = layout.panelY + layout.railTop
        val y = top + (layout.brandH - layout.px(14f) - size) / 2
        val tint = ((Draw.alpha * 255).toInt() shl 24) or 0xFFFFFF
        RoundedRectRenderer.submit(Draw.graphics, x, y, x + size, y + size, tint, tint, tint, tint, Corners(layout.px(6f)), 0f, LOGO)
        Draw.tracked("ASHY", x + size + layout.px(10f), Draw.centredY(y, size, layout.wordSize), layout.wordSize, 0xFFF0F1F1.toInt(), layout.wordSize * 0.14f)
        Paint.hairline(entryX, top + layout.brandH, entryW, ui.theme.hairline)
    }

    private fun renderSections(mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val theme = ui.theme
        val x = entryX + layout.subIndent
        val w = entryW - layout.subIndent
        val height = sectionsFull * open
        Draw.clip(layout.panelX, sectionsTop, layout.railW, height) {
            Paint.hairlineV(x - layout.px(10f), sectionsTop + layout.px(2f), height - layout.px(5f), theme.hairline)
            Draw.faded(open) {
                sections.forEachIndexed { i, section ->
                    val y = sectionY(i)
                    val current = section === ui.page.section
                    val hovered = Paint.inside(mouseX, mouseY, x, y, w, layout.subH)
                    if (current || hovered) Draw.round(x, y, w, layout.subH, layout.subRadius, if (current) theme.glider else theme.hoverWash)
                    if (current) Paint.indicator(layout, theme, x - layout.px(5f), y + layout.px(7f), layout.subH - layout.px(14f))
                    Draw.text(GuiCategory.sectionLabel(section), x + layout.px(10f), Draw.centredY(y, layout.subH, layout.subSize), layout.subSize, ink(current, hovered))
                }
            }
        }
    }

    private fun renderScrollFades() {
        val layout = ui.layout
        val ground = ui.theme.rail
        val clear = ground and 0xFFFFFF
        val h = layout.px(18f)
        val w = layout.railW - 1f
        if (scroll > 0.5f) Draw.gradient(layout.panelX, listTop, w, h, ground, ground, clear, clear)
        if (overflow - scroll > 0.5f) Draw.gradient(layout.panelX, listBottom - h, w, h, clear, clear, ground, ground)
    }

    /** The page a click here opens. */
    fun pageAt(mouseX: Float, mouseY: Float): Page? {
        val layout = ui.layout
        if (Paint.inside(mouseX, mouseY, entryX, settingsY, entryW, layout.catH)) return ui.page.copy(settings = true)
        if (mouseY < listTop || mouseY >= listBottom) return null
        if (open > 0.5f) {
            val x = entryX + layout.subIndent
            sections.forEachIndexed { i, section ->
                if (Paint.inside(mouseX, mouseY, x, sectionY(i), entryW - layout.subIndent, layout.subH)) return Page(GuiCategory.SKYBLOCK, section)
            }
        }
        return GuiCategory.entries.firstOrNull { Paint.inside(mouseX, mouseY, entryX, categoryY(it), entryW, layout.catH) }?.let { Page(it, ui.page.section) }
    }

    fun scrolled(amount: Float) {
        scrollTarget -= amount * ui.layout.px(48f)
    }

    private companion object {
        val LOGO: Identifier = Identifier.fromNamespaceAndPath("ashyaddon", "icon.png")
    }
}
