package com.ashyaddon.gui

import com.mojang.blaze3d.platform.InputConstants
import kotlin.math.sign

/** The dropdown of a setting with a fixed list of choices. */
class Selector(private val ui: AshyGui) {

    class Choices(val owner: Any, val options: List<String>, val index: () -> Int, val pick: (Int) -> Unit)

    private var target: Choices? = null
    private var leaving: Choices? = null
    private var anchorX = 0f
    private var anchorY = 0f
    private var anchorW = 0f
    private var scroll = 0
    private var highlight = 0
    private var hovered = -1

    val isOpen get() = target != null

    fun isOpenFor(owner: Any) = target?.owner === owner

    fun open(choices: Choices) {
        target = choices
        leaving = choices
        highlight = choices.index()
        hovered = -1
        scroll = (highlight - ROWS / 2).coerceIn(0, maxScroll(choices))
    }

    fun close() {
        target = null
    }

    /** Called by the open field's row, so the list follows it. */
    fun anchor(x: Float, y: Float, w: Float) {
        anchorX = x
        anchorY = y
        anchorW = w
    }

    private fun maxScroll(choices: Choices) = (choices.options.size - ROWS).coerceAtLeast(0)

    fun render(mouseX: Float, mouseY: Float) {
        val open = ui.motions.slide("selector:open", isOpen, 420f)
        val shown = leaving ?: return
        if (open <= 0.002f) {
            if (!isOpen) leaving = null
            return
        }
        val layout = ui.layout
        val theme = ui.theme
        val size = layout.fieldSize
        val rows = minOf(shown.options.size, ROWS)
        val rowH = layout.optionH
        val inset = layout.px(5f)
        val full = rows * rowH + inset * 2
        val h = full * open
        val widest = shown.options.maxOf { Draw.width(it, size) }
        val w = maxOf(anchorW, widest + layout.px(56f)).coerceAtMost(layout.drawerW - layout.px(8f))
        val x = anchorX.coerceAtMost(layout.panelRight - w - layout.px(8f))
        val below = anchorY + layout.fieldH + inset
        val upward = layout.panelBottom - below < full && anchorY - full - inset > layout.panelY
        val top = (if (upward) anchorY - inset - h else below) + (1f - open) * layout.px(if (upward) 7f else -7f)
        hovered = -1

        Draw.faded(open) {
            Paint.popup(layout, theme, x, top, w, h)
            Draw.clip(x, top, w, h) {
                for (row in 0 until rows) {
                    val index = scroll + row
                    val y = top + inset * open + row * rowH
                    // each row comes in a moment after the one above it
                    val delay = row * 35f / 420f
                    val reveal = ((open - delay) / (1f - delay)).coerceIn(0f, 1f)
                    val selected = index == shown.index()
                    if (isOpen && Paint.inside(mouseX, mouseY, x, y, w, rowH) && mouseY < top + h) hovered = index
                    if (selected || index == hovered || index == highlight) {
                        Draw.round(x + inset, y, w - inset * 2, rowH, layout.fieldRadius, if (selected) theme.menuRowSelected else theme.menuRowHover)
                    }
                    Draw.faded(reveal) {
                        Draw.text(
                            Draw.fit(shown.options[index], w - layout.px(46f), size), x + inset + layout.px(9f) - (1f - reveal) * layout.px(8f),
                            Draw.centredY(y, rowH, size), size, if (selected) theme.textBright else theme.textLabel
                        )
                        if (selected) Paint.check(x + w - layout.px(19f), y + rowH / 2, layout.px(9f), layout.px(1.5f).coerceAtLeast(1.2f), theme.textBright)
                    }
                }
            }
            val arrowX = x + w - layout.px(11f)
            if (scroll > 0) Paint.chevron(arrowX, top + layout.px(9f), layout.px(6f), 180f, layout.line, theme.textFaint)
            if (scroll < maxScroll(shown)) Paint.chevron(arrowX, top + h - layout.px(9f), layout.px(6f), 0f, layout.line, theme.textFaint)
        }
    }

    fun click() {
        target?.let { if (hovered in it.options.indices) it.pick(hovered) }
        close()
    }

    fun scrolled(amount: Float) {
        target?.let { scroll = (scroll - amount.sign.toInt()).coerceIn(0, maxScroll(it)) }
    }

    fun keyPressed(key: Int) {
        val choices = target ?: return
        when (key) {
            InputConstants.KEY_ESCAPE -> close()
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                choices.pick(highlight)
                close()
            }
            InputConstants.KEY_DOWN -> move(choices, 1)
            InputConstants.KEY_UP -> move(choices, -1)
        }
    }

    private fun move(choices: Choices, by: Int) {
        highlight = (highlight + by).mod(choices.options.size)
        scroll = scroll.coerceIn((highlight - ROWS + 1).coerceAtLeast(0), highlight)
    }

    private companion object {
        const val ROWS = 8
    }
}
