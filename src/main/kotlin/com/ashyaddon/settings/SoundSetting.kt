package com.ashyaddon.settings

import androidx.compose.runtime.*
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.clickgui.GuiTheme
import com.odtheking.odin.clickgui.settings.RenderableSetting
import com.odtheking.odin.clickgui.settings.Saving
import com.odtheking.odin.clickgui.ui.AnimatedVisibility
import com.odtheking.odin.clickgui.ui.SettingRow
import com.odtheking.odin.clickgui.ui.components.Gap
import com.odtheking.odin.clickgui.ui.components.TextBox
import com.odtheking.odin.clickgui.ui.components.background
import com.odtheking.odin.clickgui.ui.components.outlined
import com.odtheking.odin.clickgui.ui.components.textMiddle
import com.odtheking.odin.utils.Colors
import com.odtheking.odin.utils.ui.compose.*
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvent

/** A sound picked from a searchable list of everything the game can play. The value is its id, blank for the normal sound. */
class SoundSetting(name: String, desc: String, private val pitch: () -> Double) : RenderableSetting<String>(name, desc), Saving {

    override val default = ""
    override var value = default

    fun play(): Boolean {
        val id = Identifier.tryParse(value.trim()) ?: return false
        mc.execute { mc.soundManager.play(SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id), pitch().toFloat())) }
        return true
    }

    @Composable
    override fun Content() {
        var open by remember { mutableStateOf(false) }
        OnDismiss { open = false }

        Column {
            SettingRow(height = LABEL_HEIGHT)
            Box().size(GuiTheme.INNER_WIDTH, BOX_HEIGHT).offset({ GuiTheme.PADDING })
                .clickable { open = !open }
                .outlined()
                .drawBehind { graphics -> graphics.textMiddle(fit(value), x + TEXT_INSET, y, bottom) }
            AnimatedVisibility(open) { Picker() }
            Gap(GAP)
        }
    }

    @Composable
    private fun Picker() {
        val host = LocalHost.current
        val focus = remember { FocusRequester() }
        DisposableEffect(host) {
            host.focus(focus)
            onDispose {}
        }
        var search by remember { mutableStateOf("") }
        val all = remember { listOf("") + mc.soundManager.availableSounds.map(::idText).sorted() }
        val found = remember(search) {
            val wanted = search.trim().replace(' ', '_')
            all.filter { wanted in it || shown(it).contains(wanted, true) }
        }
        val scroll = remember(search) { ScrollState(ROW_HEIGHT * 2) }

        Column {
            Gap(GAP)
            TextBox(search, { search = it }, "Search sounds...", focusRequester = focus)
                .size(GuiTheme.INNER_WIDTH, BOX_HEIGHT).offset({ GuiTheme.PADDING })
            Gap(GAP)
            SoundList(found, scroll)
        }.width(GuiTheme.ROW_WIDTH)
    }

    // one node for the whole list: a node per sound would be well over a thousand of them measured every frame
    @Composable
    private fun SoundList(sounds: List<String>, scroll: ScrollState) {
        val height = minOf(sounds.size, ROWS) * ROW_HEIGHT
        scroll.maxScroll = sounds.size * ROW_HEIGHT - height

        Box().size(GuiTheme.INNER_WIDTH, height).offset({ GuiTheme.PADDING })
            .clip()
            .onScroll { amount ->
                scroll.by(amount)
                scroll.maxScroll > 0
            }
            .pointerInput { event ->
                if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return@pointerInput false
                sounds.getOrNull((event.y().toInt() - y - scroll.offset) / ROW_HEIGHT)?.let {
                    value = it
                    if (it.isNotEmpty()) play()
                }
                true
            }
            .background()
            .drawBehind { graphics ->
                val first = -scroll.offset / ROW_HEIGHT
                for (index in first until minOf(first + ROWS, sounds.size)) {
                    val top = y + scroll.offset + index * ROW_HEIGHT
                    val sound = sounds[index]
                    if (Pointer.isOver(x, top, width, ROW_HEIGHT)) graphics.fill(x, top, right, top + ROW_HEIGHT, GuiTheme.background.rgba)
                    graphics.textMiddle(fit(sound), x + TEXT_INSET, top, top + ROW_HEIGHT, (if (sound == value) GuiTheme.accent else Colors.WHITE).rgba)
                }
            }
    }

    override fun write(gson: Gson): JsonElement = JsonPrimitive(value)

    override fun read(element: JsonElement, gson: Gson) {
        element.asString?.let { value = it }
    }

    private companion object {
        const val LABEL_HEIGHT = 17
        const val BOX_HEIGHT = 20
        const val ROW_HEIGHT = 14
        const val ROWS = 8
        const val GAP = 3
        const val TEXT_INSET = 4
        // the groups nearly every sound is in, left out so the rest of the name fits
        val GROUP = Regex("^(?:entity|block|item)\\.")

        fun idText(id: Identifier) = if (id.namespace == Identifier.DEFAULT_NAMESPACE) id.path else id.toString()

        fun shown(sound: String) = if (sound.isBlank()) "Normal" else sound.removePrefix("minecraft:").replace(GROUP, "")

        fun fit(sound: String): String = mc.font.plainSubstrByWidth(shown(sound), GuiTheme.INNER_WIDTH - TEXT_INSET * 2)
    }
}
