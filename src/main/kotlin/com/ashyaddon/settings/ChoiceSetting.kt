package com.ashyaddon.settings

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import com.odtheking.odin.clickgui.settings.Saving
import com.odtheking.odin.clickgui.settings.Setting

/** A dropdown whose choices can change while the game runs. A saved choice that's gone counts as the default. */
class ChoiceSetting(name: String, override val default: String, desc: String, val options: () -> List<String>) : Setting<String>(name, desc), Saving {

    private var picked = default

    override var value: String
        get() = if (picked in options()) picked else default
        set(value) {
            picked = value
        }

    override fun write(gson: Gson): JsonElement = JsonPrimitive(picked)

    override fun read(element: JsonElement, gson: Gson) {
        element.asString?.let { picked = it }
    }
}
