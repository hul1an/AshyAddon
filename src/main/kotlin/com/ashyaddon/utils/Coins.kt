package com.ashyaddon.utils

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object Coins {
    fun format(value: Double): String {
        val size = abs(value)
        val sign = if (value < 0) "-" else ""
        return when {
            size >= 1e9 -> sign + String.format(Locale.ROOT, "%.2fB", size / 1e9)
            size >= 1e6 -> sign + String.format(Locale.ROOT, "%.2fM", size / 1e6)
            size >= 1e3 -> sign + String.format(Locale.ROOT, "%.1fk", size / 1e3)
            else -> sign + size.roundToLong()
        }
    }

    /** Reads "1.2b", "500m", "12k" or "12,345". */
    fun amountOf(text: String): Double {
        var number = text.replace(",", "").trim()
        if (number.isEmpty()) return 0.0
        val scale = when (number.last().lowercaseChar()) {
            'k' -> 1e3
            'm' -> 1e6
            'b' -> 1e9
            else -> 1.0
        }
        if (scale != 1.0) number = number.dropLast(1)
        return number.toDoubleOrNull()?.times(scale) ?: 0.0
    }
}
