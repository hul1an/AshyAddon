package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.utils.ashyMessage
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.odtheking.odin.clickgui.settings.Saving
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.features.Module
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files

/** Profiles hold only this addon's modules; Odin's own settings stay as they are. */
object ConfigProfiles : Module(
    name = "(A) Config Profiles",
    category = Categories.MISC,
    description = "Save your setup under a name and load it back."
) {
    private val profile by StringSetting("Name", "default", 32, desc = "The profile to load. Type a new name to start a blank one.", placeholder = "default")
    private val autosave by BooleanSetting("Autosave", true, desc = "Saves the profile when you turn this off.")

    private val folder = FabricLoader.getInstance().configDir.resolve("ashyaddon").resolve("profiles")
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val FILE_NAME = Regex("[A-Za-z0-9_ -]{1,32}")

    /** Set by AshyAddon once every module is registered. */
    var modules: List<Module> = emptyList()

    override fun onEnable() {
        super.onEnable()
        val name = name() ?: return
        if (Files.exists(folder.resolve("$name.json"))) {
            load(name)
            ashyMessage("Profile loaded: $name")
        } else if (save(name)) ashyMessage("Profile created: $name")
    }

    override fun onDisable() {
        name()?.let { if (autosave && save(it)) ashyMessage("Profile saved: $it") }
        super.onDisable()
    }

    private fun name(): String? {
        val name = profile.trim()
        if (FILE_NAME.matches(name)) return name
        ashyMessage("Profile names are letters, numbers, spaces, - and _ only.")
        return null
    }

    private fun save(name: String): Boolean = runCatching {
        val root = JsonArray()
        for (module in modules) {
            if (module === this) continue
            root.add(JsonObject().apply {
                addProperty("name", module.name)
                addProperty("enabled", module.enabled)
                add("settings", JsonObject().apply {
                    for ((key, setting) in module.settings) if (setting is Saving) add(key, setting.write(gson))
                })
            })
        }
        Files.createDirectories(folder)
        Files.writeString(folder.resolve("$name.json"), gson.toJson(root))
    }.onFailure { ashyMessage("Couldn't save profile $name: ${it.message}") }.isSuccess

    private fun load(name: String) {
        val byName = modules.filter { it !== this }.associateBy { it.name.lowercase() }
        val root = runCatching { JsonParser.parseString(Files.readString(folder.resolve("$name.json"))).asJsonArray }
            .getOrElse { return ashyMessage("Couldn't read profile $name: ${it.message}") }
        for (element in root) {
            val entry = element.asJsonObject
            val module = byName[entry["name"].asString.lowercase()] ?: continue
            entry["settings"]?.asJsonObject?.entrySet()?.forEach { (key, value) ->
                (module.settings[key] as? Saving)?.read(value, gson)
            }
            if (entry["enabled"].asBoolean != module.enabled) module.toggle()
        }
        config?.save()
    }
}
