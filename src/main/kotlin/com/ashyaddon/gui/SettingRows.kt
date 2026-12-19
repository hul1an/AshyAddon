package com.ashyaddon.gui

import com.ashyaddon.settings.ChoiceSetting
import com.ashyaddon.settings.SoundSetting
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.clickgui.HudManager
import com.odtheking.odin.clickgui.settings.Setting
import com.odtheking.odin.clickgui.settings.impl.ActionSetting
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.HUDSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.clickgui.settings.impl.label
import kotlin.math.abs

fun Setting<*>.isDefault(): Boolean = when (this) {
    is HUDSetting, is ActionSetting -> true
    // numbers come back off their step a hair away from the default
    is NumberSetting<*> -> abs((value as Number).toDouble() - (default as Number).toDouble()) < 1e-6
    else -> value == default
}

/** How each kind of Odin setting is drawn in the drawer, and what a click on it does. */
class SettingRows(private val ui: AshyGui) {

    private var dragging: NumberSetting<*>? = null
    private var trackX = 0f
    private var trackW = 0f

    fun height(setting: Setting<*>): Float {
        val layout = ui.layout
        return layout.settingPadY * 2 + when (setting) {
            is NumberSetting<*> -> layout.px(34f)
            is SelectorSetting<*>, is ChoiceSetting, is StringSetting, is SoundSetting -> layout.px(23f) + layout.fieldH
            is ActionSetting -> layout.fieldH
            else -> layout.px(LABEL_H)
        }
    }

    fun labelCentre(setting: Setting<*>, y: Float): Float =
        y + ui.layout.settingPadY + if (setting is ActionSetting) ui.layout.fieldH / 2 else ui.layout.px(LABEL_H) / 2

    private fun fieldY(y: Float) = y + ui.layout.settingPadY + ui.layout.px(23f)

    private fun sliderY(y: Float) = y + ui.layout.settingPadY + ui.layout.px(27f)

    private fun numberW() = ui.layout.px(72f)

    private fun keyText(setting: KeybindSetting) = when {
        ui.binding === setting -> "Press a key…"
        setting.value == InputConstants.UNKNOWN -> "None"
        else -> setting.value.displayName.string
    }

    private fun chipW(text: String) = (Draw.width(text, ui.layout.fieldSize) + ui.layout.px(20f)).coerceAtLeast(ui.layout.px(44f))

    fun render(setting: Setting<*>, x: Float, y: Float, w: Float, mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val theme = ui.theme
        val size = layout.fieldSize
        val centre = labelCentre(setting, y)
        val right = x + w
        val hovered = Paint.inside(mouseX, mouseY, x, y, w, height(setting))

        if (setting is ActionSetting) {
            Paint.button(layout, theme, setting.name, x, y + layout.settingPadY, w, layout.fieldH, hovered)
            return
        }

        var taken = 0f
        when (setting) {
            is BooleanSetting -> {
                val on = ui.motions.slide("${ui.drawer.key(setting)}:on", setting.value, 220f, initial = if (setting.value) 1f else 0f)
                Paint.toggle(layout, theme, right - layout.switchW, centre - layout.switchH / 2, on)
                taken = layout.switchW
            }
            is NumberSetting<*> -> {
                taken = numberW()
                if (ui.text.editing(setting)) {
                    val boxH = layout.px(24f)
                    Paint.box(layout, right - taken, centre - boxH / 2, taken, boxH, layout.px(4f), theme.field, theme.fieldBorderActive)
                    ui.text.render(theme, right - taken + layout.px(6f), centre - boxH / 2, taken - layout.px(12f), boxH, size)
                } else Draw.textRight(setting.display, right, Draw.centredY(centre, 0f, size), size, if (hovered) theme.textBright else theme.textMuted)
                Paint.slider(theme, x, sliderY(y), w, layout.px(SLIDER_H), setting.percent)
            }
            is ColorSetting -> {
                taken = layout.px(34f)
                val swatchH = layout.px(19f)
                Paint.box(layout, right - taken, centre - swatchH / 2, taken, swatchH, layout.px(4f), setting.value.rgba, if (hovered) theme.fieldBorderActive else theme.fieldBorder)
            }
            is KeybindSetting -> {
                val text = keyText(setting)
                taken = chipW(text)
                val chipH = layout.px(CHIP_H)
                Paint.button(layout, theme, text, right - taken, centre - chipH / 2, taken, chipH, hovered, if (ui.binding === setting) theme.accent else theme.textLabel)
            }
            is HUDSetting -> {
                val on = ui.motions.slide("${ui.drawer.key(setting)}:on", setting.hud.enabled, 220f, initial = if (setting.hud.enabled) 1f else 0f)
                Paint.toggle(layout, theme, right - layout.switchW, centre - layout.switchH / 2, on)
                val moveW = chipW(MOVE)
                val moveX = right - layout.switchW - layout.px(10f) - moveW
                val chipH = layout.px(CHIP_H)
                Paint.button(layout, theme, MOVE, moveX, centre - chipH / 2, moveW, chipH, Paint.inside(mouseX, mouseY, moveX, centre - chipH / 2, moveW, chipH))
                taken = right - moveX
            }
            is SelectorSetting<*>, is ChoiceSetting -> {
                val top = fieldY(y)
                val open = ui.selector.isOpenFor(setting)
                if (open) ui.selector.anchor(x, top, w)
                field(x, top, w, if (setting is SelectorSetting<*>) setting.value.label else setting.value.toString(), hovered, open)
                val turn = ui.motions.slide("${ui.drawer.key(setting)}:turn", open, 320f)
                Paint.chevron(right - layout.px(15f), top + layout.fieldH / 2, layout.px(8f), turn * 180f, layout.line, theme.textMuted)
            }
            is SoundSetting -> {
                field(x, fieldY(y), w, SoundSetting.label(setting.value), hovered, ui.sounds.isOpenFor(setting))
                Paint.chevron(right - layout.px(15f), fieldY(y) + layout.fieldH / 2, layout.px(8f), -90f, layout.line, theme.textMuted)
            }
            is StringSetting -> {
                val editing = ui.text.editing(setting)
                field(x, fieldY(y), w, if (editing) "" else setting.value.ifEmpty { "—" }, hovered, editing)
                if (editing) ui.text.render(theme, x + layout.px(FIELD_PAD), fieldY(y), w - layout.px(FIELD_PAD * 2), layout.fieldH, size)
            }
        }
        Draw.text(Draw.fit(setting.name, w - taken - layout.px(10f), layout.labelSize), x, Draw.centredY(centre, 0f, layout.labelSize), layout.labelSize, theme.textLabel)
    }

    private fun field(x: Float, y: Float, w: Float, text: String, hovered: Boolean, active: Boolean) {
        val layout = ui.layout
        val theme = ui.theme
        Paint.box(
            layout, x, y, w, layout.fieldH, layout.fieldRadius,
            if (hovered || active) theme.fieldHover else theme.field, if (active) theme.fieldBorderActive else theme.fieldBorder
        )
        Draw.text(Draw.fit(text, w - layout.px(40f), layout.fieldSize), x + layout.px(FIELD_PAD), Draw.centredY(y, layout.fieldH, layout.fieldSize), layout.fieldSize, theme.textLabel)
    }

    fun click(setting: Setting<*>, x: Float, y: Float, w: Float, mouseX: Float, mouseY: Float) {
        val layout = ui.layout
        val right = x + w
        when (setting) {
            is BooleanSetting -> setting.value = !setting.value
            is NumberSetting<*> -> when {
                mouseY >= sliderY(y) - layout.px(8f) -> {
                    dragging = setting
                    trackX = x
                    trackW = w
                    dragged(mouseX)
                }
                mouseX >= right - numberW() -> type(setting)
            }
            is ColorSetting -> ui.colours.open(setting, right - layout.px(208f), labelCentre(setting, y) + layout.px(16f))
            is KeybindSetting -> ui.binding = setting
            is HUDSetting -> when {
                mouseX >= right - layout.switchW -> setting.hud.enabled = !setting.hud.enabled
                mouseX >= right - layout.switchW - layout.px(10f) - chipW(MOVE) -> mc.gui.setScreen(HudManager)
            }
            is SelectorSetting<*> -> ui.selector.open(Selector.Choices(setting, setting.options.map { it.label }, { setting.options.indexOf(setting.value) }, { pick(setting, it) }))
            is ChoiceSetting -> setting.options().let { names -> ui.selector.open(Selector.Choices(setting, names, { names.indexOf(setting.value) }, { setting.value = names[it] })) }
            is SoundSetting -> ui.sounds.open(setting, x, fieldY(y) + layout.fieldH + layout.px(5f))
            is StringSetting -> ui.text.focus(TextEdit.Field(setting, setting.value, setting.length, onChange = { setting.value = it }))
            is ActionSetting -> setting.action()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun pick(setting: SelectorSetting<*>, index: Int) {
        (setting as Setting<Any>).value = setting.options[index]
    }

    private fun type(setting: NumberSetting<*>) {
        val shown = setting.display.trimEnd { !it.isDigit() }
        ui.text.focus(TextEdit.Field(setting, shown, 12, { it.isDigit() || it in ".,-" }, onDone = { typed ->
            if (typed != shown) typed.replace(',', '.').toDoubleOrNull()?.let { set(setting, it) }
        }), selectAll = true)
    }

    // the setting turns any number into its own type and keeps it in range
    @Suppress("UNCHECKED_CAST")
    private fun set(setting: NumberSetting<*>, value: Double) {
        (setting as NumberSetting<Double>).value = value
    }

    fun dragged(mouseX: Float): Boolean {
        val setting = dragging ?: return false
        setting.percent = Paint.sliderFraction(trackX, trackW, ui.layout.px(SLIDER_H), mouseX)
        return true
    }

    fun released() {
        dragging = null
    }

    private companion object {
        const val LABEL_H = 14f
        const val SLIDER_H = 5f
        const val CHIP_H = 26f
        const val FIELD_PAD = 11f
        const val MOVE = "Move"
    }
}
