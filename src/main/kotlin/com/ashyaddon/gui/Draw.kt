package com.ashyaddon.gui

import com.mojang.blaze3d.font.GlyphProvider
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.render.Corners
import com.odtheking.odin.utils.render.RoundedRectRenderer
import com.odtheking.odin.utils.render.pushScissor
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.font.FontOption
import net.minecraft.client.gui.font.FontSet
import net.minecraft.client.gui.font.GlyphStitcher
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition
import net.minecraft.network.chat.FontDescription
import net.minecraft.resources.Identifier
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The menu's shapes and text on Odin's rounded rectangle renderer. Everything is in window pixels, whatever the GUI scale is. */
object Draw {
    lateinit var graphics: GuiGraphicsExtractor
    var alpha = 1f

    // where Roboto's top and the middle of its capitals sit, as parts of the font size
    private const val ASCENT = 0.928f
    private const val HALF_CAPITAL = 0.355f
    // Minecraft puts a font's baseline this far under the y it's given
    private const val BASELINE = 7f

    private val fonts = HashMap<Int, Font>()

    inline fun frame(target: GuiGraphicsExtractor, block: () -> Unit) {
        graphics = target
        alpha = 1f
        target.pose().pushMatrix()
        target.pose().scale(1f / mc.window.guiScale)
        block()
        target.pose().popMatrix()
    }

    /** Puts what follows over everything drawn so far. */
    fun layer() = graphics.nextStratum()

    inline fun faded(factor: Float, block: () -> Unit) {
        val before = alpha
        alpha *= factor.coerceIn(0f, 1f)
        block()
        alpha = before
    }

    inline fun moved(x: Float, y: Float, angle: Float = 0f, block: () -> Unit) {
        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate(x, y)
        if (angle != 0f) pose.rotate(angle)
        block()
        pose.popMatrix()
    }

    inline fun clip(x: Float, y: Float, w: Float, h: Float, block: () -> Unit) {
        if (w <= 0f || h <= 0f) return
        graphics.pushScissor(floor(x).toInt(), floor(y).toInt(), ceil(x + w).toInt(), ceil(y + h).toInt())
        block()
        graphics.disableScissor()
    }

    private fun shade(colour: Int) = ((colour ushr 24) * alpha).roundToInt() shl 24 or (colour and 0xFFFFFF)

    fun rect(x: Float, y: Float, w: Float, h: Float, colour: Int, corners: Corners = Corners.NONE) = gradient(x, y, w, h, colour, colour, colour, colour, corners)

    fun round(x: Float, y: Float, w: Float, h: Float, radius: Float, colour: Int) = rect(x, y, w, h, colour, Corners(radius))

    /** Colours go clockwise from the top left. */
    fun gradient(x: Float, y: Float, w: Float, h: Float, topLeft: Int, topRight: Int, bottomRight: Int, bottomLeft: Int, corners: Corners = Corners.NONE) {
        if (w <= 0f || h <= 0f) return
        RoundedRectRenderer.submit(graphics, x, y, x + w, y + h, shade(topLeft), shade(topRight), shade(bottomRight), shade(bottomLeft), corners, 0f)
    }

    fun border(x: Float, y: Float, w: Float, h: Float, radius: Float, thickness: Float, colour: Int) {
        if (w <= 0f || h <= 0f) return
        val shaded = shade(colour)
        RoundedRectRenderer.submit(graphics, x, y, x + w, y + h, shaded, shaded, shaded, shaded, Corners(radius), thickness)
    }

    fun shadow(x: Float, y: Float, w: Float, h: Float, blur: Float, radius: Float, colour: Int = 0x7D000000) {
        if (w <= 0f || h <= 0f) return
        RoundedRectRenderer.submitShadow(graphics, x - 1f, y - 1f, x + w + 1f, y + h + 1f, shade(colour), Corners(radius + 1f), blur)
    }

    fun circle(x: Float, y: Float, radius: Float, colour: Int) = round(x - radius, y - radius, radius * 2, radius * 2, radius, colour)

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, thickness: Float, colour: Int) {
        val length = hypot(x2 - x1, y2 - y1) + thickness
        moved((x1 + x2) / 2, (y1 + y2) / 2, atan2(y2 - y1, x2 - x1)) {
            round(-length / 2, -thickness / 2, length, thickness, thickness / 2, colour)
        }
    }

    // one font per pixel size: Minecraft doesn't smooth text it scales, so scaled text comes out ragged
    private fun font(size: Float): Font = fonts.getOrPut(size.roundToInt()) {
        val pixels = size.roundToInt()
        val definition = TrueTypeGlyphProviderDefinition(
            Identifier.fromNamespaceAndPath("ashyaddon", "roboto-medium.ttf"), pixels.toFloat(), 1f, TrueTypeGlyphProviderDefinition.Shift.NONE, ""
        )
        val provider = definition.unpack().left().get().load(mc.resourceManager)
        val set = FontSet(GlyphStitcher(mc.textureManager, Identifier.fromNamespaceAndPath("ashyaddon", "menu_font_$pixels")))
        set.reload(listOf(GlyphProvider.Conditional(provider, FontOption.Filter.ALWAYS_PASS)), emptySet())
        Font(object : Font.Provider {
            override fun glyphs(description: FontDescription) = set.source(false)
            override fun effect() = set.whiteGlyph()
        })
    }

    fun width(text: String, size: Float): Float = font(size).splitter.stringWidth(text)

    fun text(text: String, x: Float, y: Float, size: Float, colour: Int) {
        val shaded = shade(colour)
        if (text.isEmpty() || shaded ushr 24 == 0) return
        moved(x.roundToInt().toFloat(), (y + size * ASCENT - BASELINE).roundToInt().toFloat()) {
            graphics.text(font(size), text, 0, 0, shaded, false)
        }
    }

    fun textRight(text: String, right: Float, y: Float, size: Float, colour: Int) = text(text, right - width(text, size), y, size, colour)

    fun textCentred(text: String, x: Float, w: Float, y: Float, size: Float, colour: Int) = text(text, x + (w - width(text, size)) / 2, y, size, colour)

    /** The y that puts capitals in the middle of a box. */
    fun centredY(boxY: Float, boxHeight: Float, size: Float) = boxY + boxHeight / 2 + size * (HALF_CAPITAL - ASCENT)

    fun tracked(text: String, x: Float, y: Float, size: Float, colour: Int, tracking: Float) {
        var pen = x
        for (letter in text) {
            text(letter.toString(), pen, y, size, colour)
            pen += width(letter.toString(), size) + tracking
        }
    }

    fun fit(text: String, room: Float, size: Float): String {
        if (width(text, size) <= room) return text
        var length = text.length
        while (length > 1 && width(text.take(length) + "…", size) > room) length--
        return text.take(length) + "…"
    }

    fun wrap(text: String, room: Float, size: Float, maxLines: Int): List<String> {
        val lines = mutableListOf<String>()
        var line = ""
        for (word in text.split(' ')) {
            val longer = if (line.isEmpty()) word else "$line $word"
            if (line.isEmpty() || width(longer, size) <= room) line = longer
            else {
                lines += line
                line = word
            }
        }
        lines += line
        if (lines.size <= maxLines) return lines
        return lines.take(maxLines - 1) + fit(lines.drop(maxLines - 1).joinToString(" "), room, size)
    }
}
