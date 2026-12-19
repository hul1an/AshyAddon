package com.ashyaddon.gui

/** What the hovered feature or setting does, beside the mouse. */
class Tooltip(private val ui: AshyGui) {

    private var wanted = ""
    private var wantedSince = 0L
    private var shown = ""
    private var mouseX = 0f
    private var mouseY = 0f

    fun advance(copy: String?, mouseX: Float, mouseY: Float) {
        this.mouseX = mouseX
        this.mouseY = mouseY
        val now = System.currentTimeMillis()
        if (copy.orEmpty() != wanted) {
            wanted = copy.orEmpty()
            wantedSince = now
        }
        val rested = wanted.isNotEmpty() && now - wantedSince >= DELAY_MS
        if (rested && shown != wanted) {
            shown = wanted
            ui.motions.of(MOTION).snap(0f)
        }
        ui.motions.slide(MOTION, rested, if (rested) 165f else 110f, Ease.SOFT)
    }

    fun clear() {
        wanted = ""
        shown = ""
    }

    fun render() {
        val show = ui.motions.of(MOTION).value
        if (shown.isEmpty() || show <= 0.004f) return
        val layout = ui.layout
        val lines = Draw.wrap(shown, layout.tipMaxW - layout.tipPadX * 2, layout.tipSize, 4)
        val w = lines.maxOf { Draw.width(it, layout.tipSize) } + layout.tipPadX * 2
        val h = lines.size * layout.tipLine + layout.tipPadY * 2
        val edge = layout.px(8f)
        val gap = layout.px(15f)
        val x = (if (mouseX + gap + w > layout.panelRight) mouseX - gap - w else mouseX + gap).coerceIn(edge, layout.width - w - edge)
        val below = mouseY + layout.px(19f)
        val y = (if (below + h > layout.panelBottom) mouseY - layout.px(12f) - h else below).coerceIn(edge, layout.height - h - edge) + (1f - show) * layout.px(5f)
        Draw.faded(show) {
            Draw.shadow(x, y, w, h, layout.px(18f), layout.tipRadius)
            Paint.box(layout, x, y, w, h, layout.tipRadius, ui.theme.menu, ui.theme.menuBorder)
            lines.forEachIndexed { i, line -> Draw.text(line, x + layout.tipPadX, y + layout.tipPadY + i * layout.tipLine, layout.tipSize, ui.theme.text) }
        }
    }

    private companion object {
        const val MOTION = "tooltip:show"
        const val DELAY_MS = 70L
    }
}
