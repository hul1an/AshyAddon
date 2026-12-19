package com.ashyaddon.gui

import kotlin.math.roundToInt

/** Ashfall's menu themes: every colour is mixed from a dark base, a lighter one and an accent. */
enum class AshTheme(
    val label: String, val note: String,
    private val deep: Int, private val mid: Int, private val accentRgb: Int,
    borderTint: Int, borderAlpha: Float, val particles: Particles.Style
) {
    ASH("Ash", "Neutral graphite", 0x090A0C, 0x17191C, 0xD9DBDC, 0x94989C, 0.25f, Particles.Style.FRAGMENT),
    FROST("Frost", "Cool blue-gray", 0x081015, 0x15242B, 0x9BC7D8, 0x80A6BA, 0.38f, Particles.Style.FLAKE),
    EMBER("Ember", "Restrained warmth", 0x100A07, 0x2B1D16, 0xD48A54, 0xAD6F42, 0.4f, Particles.Style.SPARK),
    AMETHYST("Amethyst", "Muted violet", 0x0C0910, 0x211A2C, 0xA48BD0, 0x8570AE, 0.42f, Particles.Style.SHARD),
    VOID("Void", "Deep black-blue", 0x050507, 0x11131A, 0x8D93A5, 0x707686, 0.34f, Particles.Style.MOTE),
    VERDANT("Verdant", "Dark forest green", 0x07100B, 0x15281C, 0x78BD8F, 0x5B976F, 0.39f, Particles.Style.SPORE),
    CRIMSON("Crimson", "Dark red cinders", 0x110709, 0x30161C, 0xCF626F, 0xAE4E5B, 0.4f, Particles.Style.CINDER),
    AURORA("Aurora", "Soft teal light", 0x071013, 0x142C2E, 0x72C8C2, 0x4FA19D, 0.4f, Particles.Style.STREAK),
    SKYTILS("Skytils", "1.8.9, in blue", 0x070C12, 0x122232, 0x6FD3E8, 0x74A9BE, 0.36f, Particles.Style.PIXEL),
    DOOM("Doom", "1993, in rust", 0x0D0605, 0x2B120E, 0xE4553A, 0xB2604A, 0.42f, Particles.Style.BLOOD);

    val swatches = listOf(opaque(deep), opaque(mid), opaque(accentRgb))
    val accent = opaque(accentRgb)
    val onAccent = if (luminance(accentRgb) > 0.55f) 0xFF15171A.toInt() else 0xFFF3F5F7.toInt()
    val scrim = 0x8C030405.toInt()
    val panel = alpha(deep, 0.91f)
    val panelBorder = alpha(borderTint, borderAlpha)
    val rail = alpha(deep, 0.95f)
    val railDivider = alpha(mix(mid, accentRgb, 0.12f), 0.85f)
    val workTop = alpha(mix(mid, WHITE, 0.04f), 0.8f)
    val workBottom = alpha(deep, 0.9f)
    val row = alpha(mix(deep, mid, 0.62f), 0.91f)
    val rowHover = alpha(mix(deep, mid, 0.8f), 0.96f)
    val rowActive = alpha(mix(deep, mid, 0.9f), 0.98f)
    val rowBorder = opaque(mix(deep, mid, 1.35f))
    val rowBorderHover = opaque(mix(mid, WHITE, 0.14f))
    val rowBorderActive = opaque(mix(mid, WHITE, 0.28f))
    val drawer = alpha(mix(deep, mid, 0.3f), 0.985f)
    val drawerBorder = opaque(mix(mid, WHITE, 0.08f))
    val hairline = alpha(mix(mid, WHITE, 0.05f), 0.85f)
    val field = opaque(mix(deep, mid, 0.72f))
    val fieldHover = opaque(mid)
    val fieldBorder = opaque(mix(mid, WHITE, 0.1f))
    val fieldBorderActive = opaque(mix(mid, WHITE, 0.26f))
    val menu = opaque(mix(deep, mid, 1.15f))
    val menuBorder = opaque(mix(mid, WHITE, 0.16f))
    val menuRowHover = opaque(mix(mid, WHITE, 0.08f))
    val menuRowSelected = opaque(mix(mid, WHITE, 0.2f))
    val glider = alpha(WHITE, 0.065f)
    val hoverWash = alpha(WHITE, 0.035f)
    val track = opaque(mix(deep, mid, 0.95f))
    val trackBorder = opaque(mix(mid, WHITE, 0.12f))
    val knob = opaque(mix(mid, WHITE, 0.42f))
    val textBright = 0xFFECEEEF.toInt()
    val text = 0xFFE7E8E9.toInt()
    val textLabel = 0xFFC1C4C6.toInt()
    val textIdle = 0xFF7D8288.toInt()
    val textHover = 0xFFD5D7D8.toInt()
    val textMuted = 0xFF7A7F85.toInt()
    val textFaint = 0xFF5A5F65.toInt()

    fun accent(alpha: Float) = alpha(accentRgb, alpha)

    override fun toString() = label

    companion object {
        fun blend(from: Int, to: Int, factor: Float): Int = mix(from, to, factor) or channel(from, to, 24, factor)
    }
}

private const val WHITE = 0xFFFFFF

private fun opaque(rgb: Int) = 0xFF000000.toInt() or rgb

private fun alpha(rgb: Int, alpha: Float) = ((alpha * 255f).roundToInt() shl 24) or rgb

// a factor over 1 carries on past the second colour
private fun mix(from: Int, to: Int, factor: Float) = channel(from, to, 16, factor) or channel(from, to, 8, factor) or channel(from, to, 0, factor)

private fun channel(from: Int, to: Int, shift: Int, factor: Float): Int {
    val start = from ushr shift and 0xFF
    return (start + ((to ushr shift and 0xFF) - start) * factor).roundToInt().coerceIn(0, 255) shl shift
}

private fun luminance(rgb: Int) = (0.2126f * (rgb shr 16 and 0xFF) + 0.7152f * (rgb shr 8 and 0xFF) + 0.0722f * (rgb and 0xFF)) / 255f
