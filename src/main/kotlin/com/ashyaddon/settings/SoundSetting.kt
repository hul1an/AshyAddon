package com.ashyaddon.settings

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.clickgui.settings.Saving
import com.odtheking.odin.clickgui.settings.Setting
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvent

/** A sound picked from a searchable list of everything the game can play. The value is its id, blank for the normal sound. */
class SoundSetting(name: String, desc: String, private val pitch: () -> Double) : Setting<String>(name, desc), Saving {

    override val default = ""
    override var value = default

    fun play(sound: String = value): Boolean {
        val id = Identifier.tryParse(sound.trim()) ?: return false
        mc.execute { mc.soundManager.play(SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id), pitch().toFloat())) }
        return true
    }

    override fun write(gson: Gson): JsonElement = JsonPrimitive(value)

    override fun read(element: JsonElement, gson: Gson) {
        element.asString?.let { value = it }
    }

    companion object {
        // the groups nearly every sound is in, left out so the rest of the name fits
        private val GROUP = Regex("^(?:entity|block|item)\\.")

        /** Every sound there is, after the blank one. */
        fun available(): List<String> = listOf("") + mc.soundManager.availableSounds.map(::idText).sorted()

        private fun idText(id: Identifier) = if (id.namespace == Identifier.DEFAULT_NAMESPACE) id.path else id.toString()

        fun label(sound: String) = if (sound.isBlank()) "Normal" else sound.removePrefix("minecraft:").replace(GROUP, "")
    }
}
