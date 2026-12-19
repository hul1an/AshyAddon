package com.ashyaddon.features.skyblock

import kotlin.random.Random
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.TextColor
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket
import net.minecraft.util.StringDecomposer

/** NPC prompts put each answer on its own click event; picks the known right answer, else the green one. */
object AutoDialogue : Module(
    name = "(A) Auto Dialogue",
    category = Category.SKYBLOCK,
    description = "Clicks the right dialogue option in chat for you."
) {
    private class Option(val click: ClickEvent, val text: String, val colour: Int)

    /** Words an answer must contain, or an exact answer that only counts when [with] are the other options. */
    private class Answer(val words: List<String>, val with: List<String>) {
        fun matches(option: String): Boolean {
            if (with.isNotEmpty()) return option == norm(words.first())
            val padded = " $option "
            return words.all { " ${norm(it)} " in padded }
        }
    }

    private fun has(vararg words: String) = Answer(words.toList(), emptyList())
    private fun exactly(text: String, vararg with: String) = Answer(listOf(text), with.toList())

    private val PROMPTS = listOf("Select an option:", "Select the appropriate Barry rhetoric:")
    private val ANSWERS = listOf(
        has("progressive"),
        exactly("5", "3", "4"),
        has("20k", "40k", "70k", "100k"),
        has("10%", "20%", "30%", "40%", "50%"),
        exactly("32,000", "26,000", "55,000"),
        has("give 300 motes"),
        has("patience comes to those who wait"),
        has("bad proxy"),
        has("rift herald", "paid for"),
        has("his name is barry"),
        has("10 years"),
        has("caramel"),
        has("increases the odds")
    )
    // the gem memory game uses dialogue too; leave it to the player
    private const val GEMS = "❤⸕✧☘✎❈"
    private const val REPEAT_MS = 2000L
    private var lastSent: ClickEvent? = null
    private var lastSentAt = 0L
    private var pending: ClickEvent? = null
    private var answerAt = 0L

    init {
        on<MessageEvent.Chat> {
            val plain = component.string
            if (PROMPTS.none { it in plain }) return@on
            val options = options(component)
            if (options.isEmpty() || isGemGame(options)) return@on
            val chosen = choose(options) ?: return@on
            val now = System.currentTimeMillis()
            if (chosen.click == lastSent && now - lastSentAt < REPEAT_MS) return@on
            lastSent = chosen.click
            lastSentAt = now
            pending = chosen.click
            answerAt = now + Random.nextLong(250, 550)
        }
        on<WorldChangeEvent> { pending = null }
        on<TickStartEvent> {
            val click = pending ?: return@on
            if (System.currentTimeMillis() < answerAt) return@on
            pending = null
            val connection = mc.connection ?: return@on
            when (click) {
                is ClickEvent.RunCommand -> connection.sendCommand(click.command().removePrefix("/"))
                is ClickEvent.Custom -> connection.send(ServerboundCustomClickActionPacket(click.id(), click.payload()))
                else -> {}
            }
        }
    }

    private fun options(component: Component): List<Option> {
        val texts = LinkedHashMap<ClickEvent, StringBuilder>()
        val colours = HashMap<ClickEvent, Int>()
        StringDecomposer.iterateFormatted(component, Style.EMPTY) { _, style, codePoint ->
            val click = style.clickEvent
            if (click is ClickEvent.RunCommand && click.command().removePrefix("/").isNotBlank() || click is ClickEvent.Custom) {
                texts.getOrPut(click) { StringBuilder() }.appendCodePoint(codePoint)
                if (click !in colours && Character.isLetterOrDigit(codePoint)) colours[click] = style.color?.value ?: -1
            }
            true
        }
        return texts.map { (click, text) -> Option(click, text.toString().trim(), colours[click] ?: -1) }
    }

    private fun choose(options: List<Option>): Option? {
        if (options.size <= 1) return options.firstOrNull()
        known(options)?.let { return it }
        return options.firstOrNull { it.isColour(ChatFormatting.GREEN) || it.isColour(ChatFormatting.DARK_GREEN) }
            ?: options.firstOrNull { !it.isColour(ChatFormatting.RED) && !it.isColour(ChatFormatting.DARK_RED) }
            ?: options.first()
    }

    private fun known(options: List<Option>): Option? {
        for (answer in ANSWERS) {
            val hit = options.lastOrNull { answer.matches(norm(it.text)) } ?: continue
            if (answer.with.all { other -> options.any { norm(it.text) == norm(other) } }) return hit
        }
        return null
    }

    private fun isGemGame(options: List<Option>) = options.size > 1 && options.all { val bare = bare(it); bare.length == 1 && bare[0] in GEMS }

    private fun norm(text: String) = text.lowercase().replace(Regex("[^a-z0-9%]+"), " ").trim()

    private fun bare(option: Option) =
        option.text.replace(Regex("[\\u2460-\\u2473]"), "").replace(Regex("\\s+"), " ").trim().removePrefix("[").removeSuffix("]").trim()

    private fun Option.isColour(formatting: ChatFormatting) = colour == TextColor.fromLegacyFormat(formatting)?.value
}
