package com.ashyaddon.utils

import net.minecraft.network.chat.Style
import net.minecraft.util.FormattedCharSequence

/** Rewrites text as it's drawn: each key becomes its value, keeping the style of the key's first character. */
object TextSwap {
    // longest first, so a name never loses to a shorter name inside it
    @Volatile
    private var swaps: List<Pair<String, String>> = emptyList()

    fun set(map: Map<String, String>) {
        swaps = map.entries.filter { it.key.isNotEmpty() && it.key != it.value }.map { it.key to it.value }.sortedByDescending { it.first.length }
    }

    @JvmStatic
    fun swap(text: String): String {
        val current = swaps
        if (current.isEmpty() || current.none { it.first in text }) return text
        val out = StringBuilder(text.length)
        var i = 0
        outer@ while (i < text.length) {
            for ((key, value) in current) if (text.startsWith(key, i)) {
                out.append(value)
                i += key.length
                continue@outer
            }
            out.append(text[i++])
        }
        return out.toString()
    }

    @JvmStatic
    fun swap(sequence: FormattedCharSequence): FormattedCharSequence {
        val current = swaps
        if (current.isEmpty()) return sequence
        val text = StringBuilder()
        val styles = ArrayList<Style>()
        sequence.accept { _, style, codePoint ->
            val before = text.length
            text.appendCodePoint(codePoint)
            repeat(text.length - before) { styles.add(style) }
            true
        }
        val plain = text.toString()
        if (current.none { it.first in plain }) return sequence
        val outText = StringBuilder(plain.length)
        val outStyles = ArrayList<Style>(plain.length)
        var i = 0
        outer@ while (i < plain.length) {
            for ((key, value) in current) if (plain.startsWith(key, i)) {
                outText.append(value)
                repeat(value.length) { outStyles.add(styles[i]) }
                i += key.length
                continue@outer
            }
            outText.append(plain[i])
            outStyles.add(styles[i])
            i++
        }
        val result = outText.toString()
        return FormattedCharSequence { sink ->
            var index = 0
            var position = 0
            while (index < result.length) {
                val codePoint = result.codePointAt(index)
                if (!sink.accept(position++, outStyles[index], codePoint)) return@FormattedCharSequence false
                index += Character.charCount(codePoint)
            }
            true
        }
    }
}
