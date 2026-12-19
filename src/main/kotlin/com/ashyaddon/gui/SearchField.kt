package com.ashyaddon.gui

import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.input.KeyEvent

class SearchField(private val ui: AshyGui) {
    var query = ""
        private set
    var focused = false
        private set

    val active get() = query.isNotEmpty()

    private val typedAt = LongArray(MAX)
    private var focusedAt = 0L
    private var allSelected = false
    private var x = 0f
    private var y = 0f
    private var width = 0f
    private var height = 0f

    private fun focus() {
        focused = true
        allSelected = false
        focusedAt = System.currentTimeMillis()
    }

    fun blur() {
        focused = false
        allSelected = false
    }

    fun clear() {
        query = ""
        blur()
    }

    fun layout(available: Float) {
        val layout = ui.layout
        width = (available * 0.42f).coerceIn(layout.px(120f), layout.px(236f))
        height = layout.px(32f)
        x = layout.contentLeft + available - width
        y = layout.panelY + layout.workPadTop + layout.kickerSize + layout.kickerGap + (layout.titleSize - height) / 2
    }

    fun render(mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val theme = ui.theme
        val size = layout.fieldSize
        val hovered = Paint.inside(mouseX, mouseY, x, y, width, height)
        val glow = ui.motions.slide("search:focus", if (focused) 1f else if (hovered) 0.45f else 0f, 200f)
        Paint.box(
            layout, x, y, width, height, layout.fieldRadius,
            if (focused || hovered) theme.fieldHover else theme.field, AshTheme.blend(theme.fieldBorder, theme.accent, glow)
        )

        val glass = layout.px(11f)
        val glassX = x + layout.px(13f)
        val centre = y + height / 2
        val ink = if (focused) theme.textLabel else theme.textMuted
        val radius = glass * 0.38f
        Draw.border(glassX - radius, centre - glass * 0.08f - radius, radius * 2, radius * 2, radius, layout.line, ink)
        Draw.line(glassX + glass * 0.27f, centre + glass * 0.2f, glassX + glass * 0.52f, centre + glass * 0.45f, layout.line, ink)

        val textX = glassX + glass * 0.75f + layout.px(6f)
        val room = x + width - textX - layout.px(if (active) 24f else 10f)
        val textY = Draw.centredY(y, height, size)
        val typedW = Draw.width(query, size)
        Draw.clip(textX, y, room, height) {
            if (allSelected) Draw.rect(textX, y + height * 0.2f, typedW, height * 0.6f, theme.accent(0.3f))
            if (active) renderTyped(textX, textY, size) else Draw.text("Search modules", textX, textY, size, theme.textFaint)
        }
        if (focused && TextEdit.caretShown(focusedAt)) {
            Draw.rect((textX + typedW + layout.px(1f)).coerceAtMost(x + width - layout.px(24f)), y + height * 0.24f, layout.line, height * 0.52f, theme.textBright)
        }

        if (active) {
            val cross = layout.px(4.5f)
            val crossX = x + width - layout.px(13f)
            val colour = if (hovered && mouseX >= crossX - layout.px(9f)) theme.textBright else theme.textMuted
            Draw.line(crossX - cross, centre - cross, crossX + cross, centre + cross, layout.line, colour)
            Draw.line(crossX + cross, centre - cross, crossX - cross, centre + cross, layout.line, colour)
        }
    }

    // new letters fade up into place
    private fun renderTyped(textX: Float, textY: Float, size: Float) {
        val now = System.currentTimeMillis()
        var pen = textX
        query.forEachIndexed { index, letter ->
            val shown = Ease.STANDARD.at((now - typedAt[index]) / 190f)
            Draw.faded(shown) { Draw.text(letter.toString(), pen, textY + (1f - shown) * ui.layout.px(4f), size, ui.theme.textBright) }
            pen += Draw.width(letter.toString(), size)
        }
    }

    fun click(mouseX: Float, mouseY: Float): Boolean {
        if (!Paint.inside(mouseX, mouseY, x, y, width, height)) return false
        if (active && mouseX >= x + width - ui.layout.px(22f)) clear() else focus()
        return true
    }

    /** Typing anywhere in the menu starts a search. */
    fun type(text: String) {
        if (allSelected) query = ""
        focus()
        val now = System.currentTimeMillis()
        for (letter in text) {
            if (letter < ' ' || letter == '\u007f' || query.length == MAX) continue
            typedAt[query.length] = now
            query += letter
        }
    }

    fun keyPressed(event: KeyEvent): Boolean {
        if (!focused) return false
        when {
            event.isSelectAll -> allSelected = active
            event.isCopy -> if (allSelected) mc.keyboardHandler.clipboard = query
            event.isCut -> if (allSelected) {
                mc.keyboardHandler.clipboard = query
                query = ""
                focus()
            }
            event.isPaste -> type(mc.keyboardHandler.clipboard)
            else -> when (event.key) {
                InputConstants.KEY_ESCAPE -> if (active) clear() else blur()
                InputConstants.KEY_BACKSPACE, InputConstants.KEY_DELETE -> {
                    query = when {
                        allSelected -> ""
                        event.key == InputConstants.KEY_DELETE -> query
                        event.hasControlDown() -> query.trimEnd().substringBeforeLast(' ', "")
                        else -> query.dropLast(1)
                    }
                    focus()
                }
                else -> return false
            }
        }
        return true
    }

    private companion object {
        const val MAX = 48
    }
}
