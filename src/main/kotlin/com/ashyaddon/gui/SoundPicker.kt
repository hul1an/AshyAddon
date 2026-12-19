package com.ashyaddon.gui

import com.ashyaddon.settings.SoundSetting
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.input.KeyEvent

/** The searchable list of game sounds a sound setting opens. */
class SoundPicker(private val ui: AshyGui) {

    private var target: SoundSetting? = null
    private var all = emptyList<String>()
    private var shown = emptyList<String>()
    private var query = ""
    private var scroll = 0f
    private var x = 0f
    private var y = 0f

    val isOpen get() = target != null

    fun isOpenFor(setting: SoundSetting) = target === setting

    private val unit get() = ui.layout.unit
    private val innerX get() = x + PAD * unit
    private val innerW get() = (SIZE - PAD * 2) * unit
    private val searchY get() = y + (PAD + HEADER_H + GAP) * unit
    private val listY get() = searchY + (SEARCH_H + GAP) * unit
    private val playW get() = Draw.width(PLAY, ui.layout.fieldSize) + ui.layout.px(14f)
    private val maxScroll get() = (shown.size * ROW_H - LIST_H).coerceAtLeast(0f)

    fun open(setting: SoundSetting, atX: Float, atY: Float) {
        val layout = ui.layout
        val edge = layout.px(6f)
        target = setting
        x = atX.coerceIn(layout.panelX + edge, layout.panelRight - SIZE * unit - edge)
        y = atY.coerceIn(layout.panelY + edge, layout.panelBottom - SIZE * unit - edge)
        all = SoundSetting.available()
        query = ""
        filter()
        scroll = ((shown.indexOf(setting.value) - 2) * ROW_H).coerceIn(0f, maxScroll)
    }

    fun close() {
        target = null
    }

    private fun filter() {
        val wanted = query.trim().replace(' ', '_')
        shown = all.filter { it.contains(wanted, true) || SoundSetting.label(it).contains(wanted, true) }
        scroll = 0f
    }

    fun contains(mouseX: Float, mouseY: Float) = isOpen && Paint.inside(mouseX, mouseY, x, y, SIZE * unit, SIZE * unit)

    fun render(mouseX: Float, mouseY: Float) {
        val setting = target ?: return
        val layout = ui.layout
        val theme = ui.theme
        val size = layout.fieldSize
        Paint.popup(layout, theme, x, y, SIZE * unit, SIZE * unit)
        Draw.text(setting.name, innerX, Draw.centredY(y + PAD * unit, HEADER_H * unit, layout.labelSize), layout.labelSize, theme.text)

        val searchH = SEARCH_H * unit
        Paint.box(layout, innerX, searchY, innerW, searchH, layout.fieldRadius, theme.field, theme.fieldBorderActive)
        val textX = innerX + layout.px(8f)
        val typed = Draw.fit(query, innerW - layout.px(20f), size)
        Draw.text(typed.ifEmpty { "Search sounds..." }, textX, Draw.centredY(searchY, searchH, size), size, if (query.isEmpty()) theme.textFaint else theme.text)
        if (TextEdit.caretShown(0L)) Draw.rect(textX + Draw.width(typed, size) + unit, searchY + searchH * 0.25f, layout.line, searchH * 0.5f, theme.text)

        val rowH = ROW_H * unit
        val listH = LIST_H * unit
        Draw.clip(innerX, listY, innerW, listH) {
            val first = (scroll / ROW_H).toInt()
            for (index in first..((scroll + LIST_H) / ROW_H).toInt().coerceAtMost(shown.lastIndex)) {
                val sound = shown[index]
                val rowY = listY + (index * ROW_H - scroll) * unit
                val picked = sound == setting.value
                val over = Paint.inside(mouseX, mouseY, innerX, rowY, innerW, rowH) && Paint.inside(mouseX, mouseY, innerX, listY, innerW, listH)
                if (picked || over) Draw.round(innerX, rowY, innerW, rowH, layout.fieldRadius, if (picked) theme.menuRowSelected else theme.menuRowHover)
                val playable = sound.isNotEmpty()
                val room = innerW - layout.px(16f) - if (playable) playW + layout.px(6f) else 0f
                Draw.text(
                    Draw.fit(SoundSetting.label(sound), room, size), innerX + layout.px(8f), Draw.centredY(rowY, rowH, size), size,
                    if (picked || over) theme.textBright else theme.textLabel
                )
                if (playable) {
                    val playX = innerX + innerW - playW - layout.px(8f)
                    Paint.button(layout, theme, PLAY, playX, rowY + layout.px(3f), playW, rowH - layout.px(6f), over && mouseX >= playX)
                }
            }
            if (shown.isEmpty()) Draw.text("No sounds match.", innerX + layout.px(8f), Draw.centredY(listY, rowH, size), size, theme.textMuted)
        }
        Paint.scrollThumb(innerX + innerW - layout.px(3f), listY, layout.px(2f), listH, shown.size * rowH, scroll * unit, theme.textFaint)
    }

    fun click(mouseX: Float, mouseY: Float) {
        val setting = target ?: return
        if (!Paint.inside(mouseX, mouseY, innerX, listY, innerW, LIST_H * unit)) return
        val sound = shown.getOrNull((((mouseY - listY) / unit + scroll) / ROW_H).toInt()) ?: return
        if (sound.isNotEmpty() && mouseX >= innerX + innerW - playW - ui.layout.px(8f)) setting.play(sound) else setting.value = sound
    }

    fun scrolled(amount: Float) {
        scroll = (scroll - amount * ROW_H * 3).coerceIn(0f, maxScroll)
    }

    fun type(text: String) {
        query += text
        filter()
    }

    fun keyPressed(event: KeyEvent) {
        when {
            event.isPaste -> type(mc.keyboardHandler.clipboard)
            event.key == InputConstants.KEY_ESCAPE -> close()
            event.key == InputConstants.KEY_BACKSPACE -> {
                query = if (event.hasControlDown()) "" else query.dropLast(1)
                filter()
            }
        }
    }

    private companion object {
        const val SIZE = 330f
        const val PAD = 10f
        const val HEADER_H = 24f
        const val SEARCH_H = 26f
        const val ROW_H = 22f
        const val GAP = 8f
        const val LIST_H = SIZE - PAD * 2 - HEADER_H - SEARCH_H - GAP * 2
        const val PLAY = "Play"
    }
}
