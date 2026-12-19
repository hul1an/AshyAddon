package com.ashyaddon.gui

import com.ashyaddon.mixin.ColorSettingAccessor
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.Corners
import kotlin.math.roundToInt

class ColorPopup(private val ui: AshyGui) {

    private enum class Part { SQUARE, HUE, ALPHA }

    private var target: ColorSetting? = null
    private var hasAlpha = false
    // kept apart from the setting: black and grey don't remember their hue
    private var hue = 0f
    private var saturation = 0f
    private var value = 0f
    private var alpha = 1f
    private var x = 0f
    private var y = 0f
    private var drag: Part? = null

    val isOpen get() = target != null

    private val argb get() = Color(hue, saturation, value, alpha).rgba

    private val unit get() = ui.layout.unit
    private val w get() = WIDTH * unit
    private val h get() = (if (hasAlpha) HEIGHT else HEIGHT - ALPHA_H - GAP) * unit
    private val left get() = x + PAD * unit
    private val top get() = y + PAD * unit
    private val squareW get() = SQUARE_W * unit
    private val squareH get() = SQUARE_H * unit
    private val hueX get() = left + squareW + GAP * unit
    private val innerW get() = (SQUARE_W + GAP + STRIP_W) * unit
    private val alphaY get() = top + squareH + GAP * unit
    private val footerY get() = if (hasAlpha) alphaY + (ALPHA_H + GAP) * unit else alphaY
    private val hexX get() = left + (SWATCH_W + GAP) * unit
    private val hexW get() = innerW - (SWATCH_W + GAP) * unit - if (hasAlpha) Draw.width("100%", ui.layout.fieldSize) + GAP * unit else 0f

    fun open(setting: ColorSetting, atX: Float, atY: Float) {
        target = setting
        hasAlpha = (setting as Any as ColorSettingAccessor).`ashy$allowAlpha`()
        take(setting.value)
        val layout = ui.layout
        val edge = layout.px(6f)
        x = atX.coerceIn(layout.panelX + edge, layout.panelRight - w - edge)
        y = atY.coerceIn(layout.panelY + edge, layout.panelBottom - h - edge)
    }

    fun close() {
        if (ui.text.editing(this)) ui.text.blur()
        target = null
        drag = null
    }

    private fun take(colour: Color) {
        hue = colour.hue
        saturation = colour.saturation
        value = colour.brightness
        alpha = colour.alphaFloat
    }

    private fun apply() {
        target?.value = Color(hue, saturation, value, alpha)
    }

    fun render() {
        if (!isOpen) return
        val layout = ui.layout
        val theme = ui.theme
        val radius = layout.px(3f)
        val size = layout.fieldSize
        Paint.popup(layout, theme, x, y, w, h)

        val pure = Color(hue, 1f, 1f).rgba
        val corners = Corners(radius)
        Draw.gradient(left, top, squareW, squareH, WHITE, pure, pure, WHITE, corners)
        Draw.gradient(left, top, squareW, squareH, 0, 0, BLACK, BLACK, corners)
        Draw.border(left, top, squareW, squareH, radius, layout.line, theme.fieldBorder)
        val knobX = left + saturation * squareW
        val knobY = top + (1f - value) * squareH
        Draw.circle(knobX, knobY, 6f * unit, 0x66000000)
        Draw.circle(knobX, knobY, 4.6f * unit, WHITE)
        Draw.circle(knobX, knobY, 3f * unit, argb or BLACK)

        val strip = STRIP_W * unit
        val band = squareH / 6
        for (i in 0 until 6) {
            val from = Color(i / 6f, 1f, 1f).rgba
            val to = Color((i + 1) / 6f, 1f, 1f).rgba
            Draw.gradient(hueX, top + i * band, strip, band, from, from, to, to)
        }
        Draw.border(hueX, top, strip, squareH, radius, layout.line, theme.fieldBorder)
        marker(hueX, top + hue * squareH - 1.5f * unit, strip, 3f * unit)

        if (hasAlpha) {
            val alphaH = ALPHA_H * unit
            checker(left, alphaY, innerW, alphaH)
            val solid = argb or BLACK
            val clear = argb and 0xFFFFFF
            Draw.gradient(left, alphaY, innerW, alphaH, clear, solid, solid, clear)
            Draw.border(left, alphaY, innerW, alphaH, radius, layout.line, theme.fieldBorder)
            marker(left + alpha * innerW - 1.5f * unit, alphaY, 3f * unit, alphaH)
            Draw.textRight("${(alpha * 100).roundToInt()}%", left + innerW, Draw.centredY(footerY, FOOTER_H * unit, size), size, theme.textLabel)
        }

        val footerH = FOOTER_H * unit
        checker(left, footerY, SWATCH_W * unit, footerH)
        Draw.rect(left, footerY, SWATCH_W * unit, footerH, argb)
        Draw.border(left, footerY, SWATCH_W * unit, footerH, radius, layout.line, theme.fieldBorder)

        val editing = ui.text.editing(this)
        Paint.box(layout, hexX, footerY, hexW, footerH, radius, theme.field, if (editing) theme.fieldBorderActive else theme.fieldBorder)
        val pad = layout.px(5f)
        if (editing) ui.text.render(theme, hexX + pad, footerY, hexW - pad * 2, footerH, size)
        else Draw.text(hex(), hexX + pad, Draw.centredY(footerY, footerH, size), size, theme.textLabel)
    }

    private fun marker(x: Float, y: Float, w: Float, h: Float) {
        val grow = 1.5f * unit
        Draw.border(x - grow, y - if (h > w) grow else 0f, w + grow * 2, h + if (h > w) grow * 2 else 0f, grow, grow.coerceAtLeast(1f), ui.theme.textBright)
    }

    private fun checker(x: Float, y: Float, w: Float, h: Float) = Draw.clip(x, y, w, h) {
        val cell = 5f * unit
        Draw.rect(x, y, w, h, 0xFF272725.toInt())
        var row = 0
        while (row * cell < h) {
            var column = row % 2
            while (column * cell < w) {
                Draw.rect(x + column * cell, y + row * cell, cell, cell, 0xFF3A3D4A.toInt())
                column += 2
            }
            row++
        }
    }

    private fun hex() = "#" + Color(argb).hex(hasAlpha)

    /** False when the click landed outside. */
    fun click(mouseX: Float, mouseY: Float): Boolean {
        if (!Paint.inside(mouseX, mouseY, x, y, w, h)) return false
        if (Paint.inside(mouseX, mouseY, hexX, footerY, hexW, FOOTER_H * unit)) {
            if (!ui.text.editing(this)) type()
            return true
        }
        ui.text.blur()
        drag = when {
            Paint.inside(mouseX, mouseY, left, top, squareW, squareH) -> Part.SQUARE
            Paint.inside(mouseX, mouseY, hueX, top, STRIP_W * unit, squareH) -> Part.HUE
            hasAlpha && Paint.inside(mouseX, mouseY, left, alphaY, innerW, ALPHA_H * unit) -> Part.ALPHA
            else -> return true
        }
        dragged(mouseX, mouseY)
        return true
    }

    private fun type() {
        val before = target?.value ?: return
        ui.text.focus(
            TextEdit.Field(this, hex(), 9, { it == '#' || it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }, onChange = ::typed, onCancel = {
                take(before)
                apply()
            }), selectAll = true
        )
    }

    private fun typed(text: String) {
        val digits = text.removePrefix("#")
        val full = when (digits.length) {
            3 -> digits.map { "$it$it" }.joinToString("") + "FF"
            6 -> digits + "FF"
            8 -> if (hasAlpha) digits else return
            else -> return
        }
        if ('#' in full) return
        val keep = alpha
        take(Color(full))
        if (digits.length != 8) alpha = keep
        apply()
    }

    fun dragged(mouseX: Float, mouseY: Float): Boolean {
        when (drag ?: return false) {
            Part.SQUARE -> {
                saturation = ((mouseX - left) / squareW).coerceIn(0f, 1f)
                value = 1f - ((mouseY - top) / squareH).coerceIn(0f, 1f)
            }
            Part.HUE -> hue = ((mouseY - top) / squareH).coerceIn(0f, 1f)
            Part.ALPHA -> alpha = ((mouseX - left) / innerW).coerceIn(0f, 1f)
        }
        apply()
        return true
    }

    fun released() {
        drag = null
    }

    private companion object {
        const val WIDTH = 208f
        const val HEIGHT = 195f
        const val PAD = 11f
        const val SQUARE_W = 162f
        const val SQUARE_H = 124f
        const val STRIP_W = 16f
        const val GAP = 8f
        const val ALPHA_H = 14f
        const val FOOTER_H = 19f
        const val SWATCH_W = 34f
        const val WHITE = -1
        const val BLACK = 0xFF000000.toInt()
    }
}
