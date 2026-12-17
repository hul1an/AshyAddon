package com.ashyaddon.utils

import com.mojang.blaze3d.platform.NativeImage
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.ClientAsset
import net.minecraft.resources.Identifier
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/**
 * Turns any picture into a cape sheet: a 64x32 (scaled) layout with the picture on the back panel, mirrored onto
 * the front, and its edges stretched onto the sides. A picture that already is a cape sheet is used as it is.
 */
object CustomCape {
    // cape sheet layout in 64x32 pixels: back panel at 1,1 sized 10x16, front at 12,1
    private const val SHEET_W = 64
    private const val SHEET_H = 32
    private const val FACE_X = 1
    private const val FACE_Y = 1
    private const val FACE_W = 10
    private const val FACE_H = 16
    private const val BACK_X = 12
    private const val LEFT_EDGE_X = 11
    private const val BOTTOM_EDGE_X = 11
    // the cape part of a sheet, which some cape files are cropped to
    private const val CAPE_W = 22
    private const val CAPE_H = 17
    private const val MAX_SCALE = 64

    private val TEXTURE = Identifier.fromNamespaceAndPath("ashyaddon", "custom_cape")
    private val ASSET = ClientAsset.ResourceTexture(TEXTURE, TEXTURE)
    private var texture: DynamicTexture? = null

    @JvmStatic
    fun asset(): ClientAsset.Texture? = if (texture == null) null else ASSET

    /** Loads [file]; null when it worked, otherwise what went wrong. */
    fun load(file: Path): String? {
        if (!Files.isRegularFile(file)) return "no file at $file"
        val source = runCatching { ImageIO.read(file.toFile()) }.getOrNull() ?: return "that isn't an image it can read, use a png or jpg"
        val sheet = sheet(source)
        val image = NativeImage(sheet.width, sheet.height, false)
        for (px in 0 until sheet.width) for (py in 0 until sheet.height) image.setPixel(px, py, sheet.getRGB(px, py))
        release()
        val loaded = DynamicTexture({ "ashyaddon custom cape" }, image)
        mc.textureManager.register(TEXTURE, loaded)
        texture = loaded
        return null
    }

    fun release() {
        val loaded = texture ?: return
        mc.textureManager.release(TEXTURE)
        loaded.close()
        texture = null
    }

    private fun sheet(source: BufferedImage): BufferedImage {
        capeTexture(source)?.let { return it }
        val scale = maxOf(divideUp(source.width, FACE_W), divideUp(source.height, FACE_H)).coerceIn(1, MAX_SCALE)
        val sheet = BufferedImage(SHEET_W * scale, SHEET_H * scale, BufferedImage.TYPE_INT_ARGB)
        val canvas = sheet.createGraphics()
        val upscaling = sheet.width.toLong() * sheet.height >= source.width.toLong() * source.height
        canvas.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
            if (upscaling) RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR else RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        canvas.drawImage(source, FACE_X * scale, FACE_Y * scale, FACE_W * scale, FACE_H * scale, null)
        canvas.dispose()
        opaque(sheet, FACE_X * scale, FACE_Y * scale, FACE_W * scale, FACE_H * scale)
        wrap(sheet, scale)
        return sheet
    }

    private fun wrap(sheet: BufferedImage, scale: Int) {
        val faceX = FACE_X * scale
        val faceY = FACE_Y * scale
        val faceW = FACE_W * scale
        val faceH = FACE_H * scale
        for (x in 0 until faceW) for (y in 0 until faceH) sheet.setRGB(BACK_X * scale + x, faceY + y, sheet.getRGB(faceX + faceW - 1 - x, faceY + y))
        for (y in 0 until faceH) {
            val leading = sheet.getRGB(faceX, faceY + y)
            val trailing = sheet.getRGB(faceX + faceW - 1, faceY + y)
            for (x in 0 until scale) {
                sheet.setRGB(x, faceY + y, leading)
                sheet.setRGB(LEFT_EDGE_X * scale + x, faceY + y, trailing)
            }
        }
        for (x in 0 until faceW) {
            val top = sheet.getRGB(faceX + x, faceY)
            val bottom = sheet.getRGB(faceX + x, faceY + faceH - 1)
            for (y in 0 until scale) {
                sheet.setRGB(FACE_X * scale + x, y, top)
                sheet.setRGB(BOTTOM_EDGE_X * scale + x, y, bottom)
            }
        }
    }

    private fun opaque(sheet: BufferedImage, x0: Int, y0: Int, width: Int, height: Int) {
        for (x in x0 until x0 + width) for (y in y0 until y0 + height) sheet.setRGB(x, y, (0xFF000000.toInt()) or (sheet.getRGB(x, y) and 0xFFFFFF))
    }

    private fun capeTexture(source: BufferedImage): BufferedImage? {
        val width = source.width
        val height = source.height
        val scale = when {
            width == height * 2 && width % SHEET_W == 0 -> width / SHEET_W
            width * CAPE_H == height * CAPE_W && width % CAPE_W == 0 -> width / CAPE_W
            else -> return null
        }
        if (scale !in 1..MAX_SCALE) return null
        val sheet = BufferedImage(SHEET_W * scale, SHEET_H * scale, BufferedImage.TYPE_INT_ARGB)
        val canvas = sheet.createGraphics()
        canvas.drawImage(source, 0, 0, null)
        canvas.dispose()
        opaque(sheet, 0, 0, CAPE_W * scale, CAPE_H * scale)
        return sheet
    }

    private fun divideUp(value: Int, by: Int) = (value + by - 1) / by
}
