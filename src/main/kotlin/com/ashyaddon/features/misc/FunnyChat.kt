package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.utils.ashyMessage
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import com.odtheking.odin.clickgui.settings.impl.ActionSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.features.Module
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.util.Util
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.text.Normalizer

object FunnyChat : Module(
    name = "Funny Chat",
    category = Categories.MISC,
    description = "Types your chat in fullwidth or leet, like CS2 copypastas."
) {
    private enum class Style(private val label: String) {
        NORMAL("Normal chat"), FULLWIDTH("Fullwidth"), LEET("Leet"), BOTH("Both");
        override fun toString() = label
    }

    private val style by SelectorSetting("Style", Style.FULLWIDTH, desc = "Normal chat leaves what you type alone and only writes your copypastas in fullwidth. Fullwidth writes ｌｉｋｅ ｔｈｉｓ, Leet writes l1k3 7h15, Both does the two together.")
    private val openList by ActionSetting("Copypasta List", desc = "Opens copypastas.json. One copypasta per line in quotes, commas between. Typing the words of one sends the whole copypasta, symbols included.") {
        reloadIfChanged()
        Util.getPlatform().openPath(file)
    }

    private const val CHAT_LIMIT = 256
    private val CHANNELS = setOf("pc", "ac", "gc", "oc", "cc", "r", "reply", "shout")
    private val WHISPERS = setOf("msg", "w", "tell", "whisper", "message")
    private val EXAMPLES = listOf("y o u r l i f e r e v o l v e s a r o u n d g u n s l o l", "◣ ◢ You awall first Ok lets fun ◣ ◢")
    private val file: Path = FabricLoader.getInstance().configDir.resolve("ashyaddon").resolve("copypastas.json")

    private var pastas = mapOf<String, String>()
    private var loadedAt: FileTime? = null

    /** Letters and digits of [text] lowercased, with where each came from, so a copypasta matches however it was spaced. */
    private class Key(text: String) {
        val key: String
        val starts: IntArray
        val ends: IntArray

        init {
            val out = StringBuilder()
            val from = ArrayList<Int>()
            text.forEachIndexed { i, c -> if (c.isLetterOrDigit()) { out.append(c.lowercaseChar()); from.add(i) } }
            key = out.toString()
            starts = from.toIntArray()
            ends = IntArray(from.size) { from[it] + 1 }
        }

        fun find(other: String, from: Int) = key.indexOf(other, from)
    }

    init {
        ClientSendMessageEvents.MODIFY_CHAT.register { message -> if (enabled && !message.startsWith("/")) say("", message, 0) else message }
        ClientSendMessageEvents.MODIFY_COMMAND.register { command -> if (enabled) command(command) else command }
    }

    private fun command(command: String): String {
        val space = command.indexOf(' ')
        if (space < 0) return command
        val root = command.substring(0, space).lowercase()
        val start = when (root) {
            in CHANNELS -> space + 1
            in WHISPERS -> command.indexOf(' ', space + 1).takeIf { it >= 0 }?.plus(1) ?: return command
            else -> return command
        }
        // the slash the server adds back counts against the limit
        return say(command.substring(0, start), command.substring(start), 1)
    }

    private fun say(head: String, text: String, extra: Int): String {
        val pastaStyle = if (style == Style.NORMAL) Style.FULLWIDTH else style
        reloadIfChanged()
        val out = head + swap(text, pastaStyle)
        val plain = head + restyle(text, style)
        if (out.length + extra > CHAT_LIMIT && out != plain) {
            ashyMessage("That copypasta is too long for chat (${out.length + extra} of $CHAT_LIMIT characters), so your message was sent as typed.")
            return plain
        }
        return out
    }

    private fun swap(text: String, pastaStyle: Style): String {
        val typed = Key(text)
        val out = StringBuilder()
        var copied = 0
        var searched = 0
        while (true) {
            var best = -1
            var bestKey = ""
            for (key in pastas.keys) {
                val at = typed.find(key, searched)
                if (at >= 0 && (best < 0 || at < best || (at == best && key.length > bestKey.length))) {
                    best = at
                    bestKey = key
                }
            }
            if (best < 0) return out.append(restyle(text.substring(copied), style)).toString()
            val from = typed.starts[best]
            val to = typed.ends[best + bestKey.length - 1]
            out.append(restyle(text.substring(copied, from), style)).append(restyle(pastas.getValue(bestKey), pastaStyle))
            copied = to
            searched = best + bestKey.length
        }
    }

    private fun reloadIfChanged() {
        runCatching {
            if (!Files.exists(file)) {
                Files.createDirectories(file.parent)
                val examples = JsonArray().apply { EXAMPLES.forEach { add(it) } }
                Files.writeString(file, GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(examples))
            }
            val modified = Files.getLastModifiedTime(file)
            if (modified == loadedAt) return
            loadedAt = modified
            pastas = JsonParser.parseString(Files.readString(file)).asJsonArray
                .map { Normalizer.normalize(it.asString, Normalizer.Form.NFKC).trim() }
                .associateBy { Key(it).key }
                .filterKeys { it.isNotEmpty() }
        }.onFailure { ashyMessage("Your copypasta list couldn't be read. Check copypastas.json is a list of quoted lines separated by commas.") }
    }

    private fun restyle(text: String, mode: Style): String {
        if (mode == Style.NORMAL) return text
        val leet = mode != Style.FULLWIDTH
        val wide = mode != Style.LEET
        return buildString(text.length) {
            for (raw in text) {
                var c = if (leet) leet(raw) else raw
                // printable ASCII to its fullwidth form
                if (wide && c > ' ' && c <= '~') c += 0xFEE0
                append(c)
            }
        }
    }

    private fun leet(c: Char) = when (c.lowercaseChar()) {
        'a' -> '4'
        'e' -> '3'
        'i' -> '1'
        'o' -> '0'
        's' -> '5'
        't' -> '7'
        else -> c
    }
}
