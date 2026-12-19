package com.ashyaddon.gui

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The small controls the menu's parts share. */
object Paint {

    fun hairline(x: Float, y: Float, w: Float, colour: Int) = Draw.rect(x, y.roundToInt().toFloat(), w, 1f, colour)

    fun hairlineV(x: Float, y: Float, h: Float, colour: Int) = Draw.rect(x.roundToInt().toFloat(), y, 1f, h, colour)

    fun box(layout: GuiLayout, x: Float, y: Float, w: Float, h: Float, radius: Float, fill: Int, edge: Int) {
        Draw.round(x, y, w, h, radius, fill)
        Draw.border(x, y, w, h, radius, layout.line, edge)
    }

    /** A box that floats over the panel. */
    fun popup(layout: GuiLayout, theme: AshTheme, x: Float, y: Float, w: Float, h: Float) {
        Draw.shadow(x, y, w, h, layout.px(14f), layout.menuRadius)
        box(layout, x, y, w, h, layout.menuRadius, theme.menu, theme.menuBorder)
    }

    fun button(layout: GuiLayout, theme: AshTheme, text: String, x: Float, y: Float, w: Float, h: Float, hovered: Boolean, colour: Int = theme.textLabel) {
        box(layout, x, y, w, h, layout.fieldRadius, if (hovered) theme.fieldHover else theme.field, if (hovered) theme.fieldBorderActive else theme.fieldBorder)
        Draw.textCentred(text, x, w, Draw.centredY(y, h, layout.fieldSize), layout.fieldSize, if (hovered) theme.textBright else colour)
    }

    fun cardShadow(layout: GuiLayout, x: Float, y: Float, w: Float, h: Float, strength: Float) {
        if (strength > 0.01f) Draw.shadow(x, y + layout.px(3.5f) * strength, w, h, layout.px(5f), layout.rowRadius, (150 * strength).toInt() shl 24)
    }

    fun indicator(layout: GuiLayout, theme: AshTheme, x: Float, y: Float, h: Float) {
        if (Menu.indicatorLine) Draw.round(x, y, layout.indicatorW, h, layout.indicatorW / 2, theme.accent)
    }

    fun toggle(layout: GuiLayout, theme: AshTheme, x: Float, y: Float, on: Float) {
        val w = layout.switchW
        val h = layout.switchH
        box(layout, x, y, w, h, h / 2, AshTheme.blend(theme.track, theme.accent, on), AshTheme.blend(theme.trackBorder, theme.accent, on))
        val knob = layout.px(7f)
        val inset = layout.px(3f) + knob
        Draw.circle(x + inset + (w - inset * 2) * on, y + h / 2, knob, AshTheme.blend(theme.knob, theme.onAccent, on))
    }

    // the knob is a little wider than the track, so its travel stops short of both ends
    private fun knobInset(trackH: Float) = trackH * 1.05f

    fun sliderFraction(x: Float, w: Float, h: Float, mouseX: Float): Float = ((mouseX - x - knobInset(h)) / (w - knobInset(h) * 2)).coerceIn(0f, 1f)

    fun slider(theme: AshTheme, x: Float, y: Float, w: Float, h: Float, fraction: Float) {
        val knobX = x + knobInset(h) + (w - knobInset(h) * 2) * fraction.coerceIn(0f, 1f)
        Draw.round(x, y, w, h, h / 2, theme.track)
        Draw.round(x, y, knobX - x, h, h / 2, theme.accent)
        Draw.circle(knobX, y + h / 2, knobInset(h), theme.textBright)
    }

    /** Points down at 0 degrees. */
    fun chevron(x: Float, y: Float, size: Float, degrees: Float, thickness: Float, colour: Int) {
        val angle = Math.toRadians(degrees.toDouble())
        val cos = cos(angle).toFloat()
        val sin = sin(angle).toFloat()
        val arm = size / 2
        val rise = arm / 2
        val tipX = x - rise * sin
        val tipY = y + rise * cos
        Draw.line(x - arm * cos + rise * sin, y - arm * sin - rise * cos, tipX, tipY, thickness, colour)
        Draw.line(x + arm * cos + rise * sin, y + arm * sin - rise * cos, tipX, tipY, thickness, colour)
    }

    fun check(x: Float, y: Float, size: Float, thickness: Float, colour: Int) {
        val half = size / 2
        Draw.line(x - half, y, x - half * 0.25f, y + half * 0.75f, thickness, colour)
        Draw.line(x - half * 0.25f, y + half * 0.75f, x + half, y - half * 0.7f, thickness, colour)
    }

    fun scrollThumb(x: Float, y: Float, w: Float, view: Float, content: Float, scroll: Float, colour: Int) {
        if (content <= view + 0.5f) return
        val thumb = (view * view / content).coerceAtLeast(view * 0.08f)
        Draw.round(x, y + (view - thumb) * (scroll / (content - view)).coerceIn(0f, 1f), w, thumb, w / 2, colour)
    }

    fun inside(mouseX: Float, mouseY: Float, x: Float, y: Float, w: Float, h: Float) = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h
}
