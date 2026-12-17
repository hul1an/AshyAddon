package com.ashyaddon.features.render

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.CustomCape
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** Only you see the cape; it replaces your own skin's cape on the client. */
object CustomCapeModule : Module(
    name = "(A) Custom Cape",
    category = Category.RENDER,
    description = "Wear any picture as your cape. Only you see it."
) {
    private val image by StringSetting("Image", "", 512, desc = "Full path to the picture to wear, png or jpg.", placeholder = "C:\\path\\to\\cape.png")

    private var builtFrom: String? = null

    @JvmStatic
    fun active() = enabled && CustomCape.asset() != null

    init {
        on<TickStartEvent> { reload() }
    }

    override fun onEnable() {
        builtFrom = null
        reload()
        super.onEnable()
    }

    override fun onDisable() {
        CustomCape.release()
        builtFrom = null
        super.onDisable()
    }

    private fun reload() {
        val path = unquoted(image.trim())
        if (path == builtFrom) return
        builtFrom = path
        if (path.isEmpty()) return CustomCape.release()
        val file = try {
            Path.of(path)
        } catch (_: InvalidPathException) {
            CustomCape.release()
            return ashyMessage("Custom cape: that is not a file path: $path")
        }
        val failure = CustomCape.load(file) ?: return
        CustomCape.release()
        ashyMessage("Custom cape: $failure")
    }

    private fun unquoted(path: String): String {
        if (path.length < 2) return path
        val first = path.first()
        return if ((first == '"' || first == '\'') && path.last() == first) path.substring(1, path.length - 1).trim() else path
    }
}
