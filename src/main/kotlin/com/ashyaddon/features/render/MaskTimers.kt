package com.ashyaddon.features.render

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ItemTags
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.impl.ActionSetting
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.EquipmentSlot

object MaskTimers : Module(
    name = "(A) Mask Timers",
    category = Category.RENDER,
    description = "Bonzo, Spirit and Phoenix cooldowns on screen."
) {
    private val dungeonsOnly by BooleanSetting("Dungeons Only", false, desc = "Only shows the timers inside a dungeon.")
    private val header by BooleanSetting("Header", true, desc = "Shows the panel's title.")
    private val background by BooleanSetting("Background", true, desc = "Draws a plate behind the timers.")
    private val showReady by BooleanSetting("Show When Ready", true, desc = "Keeps a timer on screen after it's ready again.")
    private val invulnerability by BooleanSetting("Invulnerability Timer", true, desc = "Also counts down the invulnerability a mask gives you.")
    private val procMessage by BooleanSetting("Proc Notification", true, desc = "Says in chat when a mask procs.")
    private val readyMessage by BooleanSetting("Ready Notification", true, desc = "Says in chat when a mask is ready again.")
    private val testBonzo by ActionSetting("Test Bonzo Mask", desc = "Starts a fake Bonzo timer so you can preview the panel.") { proc(Mask.BONZO) }
    private val testSpirit by ActionSetting("Test Spirit Mask", desc = "Starts a fake Spirit timer.") { proc(Mask.SPIRIT) }
    private val testPhoenix by ActionSetting("Test Phoenix Pet", desc = "Starts a fake Phoenix timer.") { proc(Mask.PHOENIX) }
    private val testClear by ActionSetting("Clear Test Timers", desc = "Clears the fake timers.") { reset() }

    private enum class Mask(val displayName: String, val suffix: String, rgb: Int, val cooldownTicks: Int, val invulnTicks: Int, val proc: Regex, val skyblockId: String?) {
        BONZO("Bonzo", "Mask", 0x5555FF, 3600, 60, Regex("Your (?:.+ )?Bonzo's Mask saved your life!"), "BONZO_MASK"),
        SPIRIT("Spirit", "Mask", 0xFFFFFF, 600, 60, Regex("Second Wind Activated! Your Spirit Mask saved your life!"), "SPIRIT_MASK"),
        PHOENIX("Phoenix", "Pet", 0xFF5555, 1200, 80, Regex("Your Phoenix Pet saved you from certain death!"), null);

        val colour = 0xFF000000.toInt() or rgb
        val label = "$displayName $suffix"
        var cooldownLeft = 0
        var invulnLeft = 0
        var worn = false
        var announcedReady = true
    }

    private val PET_AUTO = Regex("Autopet equipped your \\[Lvl .*] (.*)! VIEW RULE")
    private val PET_SUMMON = Regex("You summoned your (.*)!")
    private val PET_DESPAWN = Regex("You despawned your .*!")
    private const val PAD = 6
    private const val ROW_H = 14
    private const val TEXT = 0xFFFFFFFF.toInt()
    private const val MUTED = 0xFF9A9AA8.toInt()
    private const val GREEN = 0xFF55FF55.toInt()
    private const val RED = 0xFFFF5555.toInt()
    private const val WIDTH = 120

    private var activePet = ""

    private val hud by HUD(name, "Bonzo, Spirit and Phoenix cooldowns.", example = { draw(true) }) {
        if (visible()) draw(false)
    }

    init {
        on<WorldChangeEvent> { reset() }
        on<TickStartEvent> {
            val helmet = mc.player?.getItemBySlot(EquipmentSlot.HEAD)?.let { ItemTags.skyblockId(it) } ?: ""
            val quiet = dungeonsOnly && !LocationUtils.isCurrentArea(Island.Dungeon)
            for (mask in Mask.entries) {
                mask.worn = if (mask.skyblockId == null) activePet.contains(mask.displayName) else helmet.contains(mask.skyblockId)
                if (mask.invulnLeft > 0) mask.invulnLeft--
                if (mask.cooldownLeft > 0) mask.cooldownLeft--
                else if (!mask.announcedReady) {
                    mask.announcedReady = true
                    if (readyMessage && !quiet) ashyMessage("§a${mask.label} is ready.")
                }
            }
        }
        on<MessageEvent.Chat> {
            val plain = message.noControlCodes
            when {
                PET_DESPAWN.containsMatchIn(plain) -> activePet = ""
                else -> (PET_SUMMON.find(plain) ?: PET_AUTO.find(plain))?.let { activePet = it.groupValues[1] }
            }
            if (!LocationUtils.isInSkyblock || dungeonsOnly && !LocationUtils.isCurrentArea(Island.Dungeon)) return@on
            val mask = Mask.entries.firstOrNull { it.proc.matches(plain.trim()) } ?: return@on
            proc(mask)
            if (procMessage) ashyMessage("§c${mask.label} procced, back in ${seconds(mask.cooldownTicks / 20f)}s.")
        }
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("ashyaddon", "mask_invulnerability")) { graphics, _ ->
            if (!enabled || !invulnerability || mc.gui.hud.isHidden) return@addLast
            val mask = Mask.entries.filter { it.invulnLeft > 0 }.maxByOrNull { it.invulnLeft } ?: return@addLast
            val left = mask.invulnLeft / 20f
            val text = Component.literal("${mask.displayName}  ${seconds(left)}")
            val pose = graphics.pose()
            pose.pushMatrix()
            pose.translate(graphics.guiWidth() / 2f, graphics.guiHeight() / 3f)
            pose.scale(1.5f, 1.5f)
            graphics.text(mc.font, text, -mc.font.width(text) / 2, -8, if (left < 1f) RED else GREEN, true)
            val bar = 64
            graphics.fill(-bar / 2, 3, bar / 2, 4, (mask.colour and 0xFFFFFF) or 0x40000000)
            graphics.fill(-bar / 2, 3, -bar / 2 + (bar * mask.invulnLeft / mask.invulnTicks), 4, if (left < 1f) RED else GREEN)
            pose.popMatrix()
        }
    }

    override fun onEnable() {
        reset()
        super.onEnable()
    }

    private fun proc(mask: Mask) {
        mask.cooldownLeft = mask.cooldownTicks
        mask.announcedReady = false
        if (invulnerability) mask.invulnLeft = mask.invulnTicks
    }

    private fun reset() {
        Mask.entries.forEach {
            it.cooldownLeft = 0
            it.invulnLeft = 0
            it.announcedReady = true
        }
        activePet = ""
    }

    private fun visible() = Mask.entries.any { it.cooldownLeft > 0 } ||
        LocationUtils.isInSkyblock && (!dungeonsOnly || LocationUtils.isCurrentArea(Island.Dungeon))

    private fun GuiGraphicsExtractor.draw(preview: Boolean): Pair<Int, Int> {
        val shown = Mask.entries.filter { preview || showReady || it.cooldownLeft > 0 }
        if (shown.isEmpty()) return 0 to 0
        val headerH = if (header) 12 else 0
        val height = PAD * 2 + headerH + shown.size * ROW_H - 4
        if (background) roundedRect(0, 0, WIDTH, height, 0xD0101014.toInt(), 4f)
        if (header) text("MASKS", PAD, PAD, Color(MUTED))
        var y = PAD + headerH
        for (mask in shown) {
            val ready = if (preview) mask == Mask.SPIRIT else mask.cooldownLeft <= 0
            val left = if (preview) mask.cooldownTicks / 40f else mask.cooldownLeft / 20f
            val recovery = if (ready) 1f else if (preview) 0.5f else 1f - mask.cooldownLeft.toFloat() / mask.cooldownTicks
            fill(PAD, y + 3, PAD + 3, y + 6, if (mask.worn || preview) mask.colour else (mask.colour and 0xFFFFFF) or 0x60000000)
            text(mask.label, PAD + 6, y, Color(mask.colour))
            val readout = if (ready) "READY" else "${seconds(left)}s"
            text(readout, WIDTH - PAD - mc.font.width(readout), y, Color(if (ready) GREEN else TEXT))
            val barW = WIDTH - PAD * 2
            fill(PAD, y + 9, PAD + barW, y + 10, (mask.colour and 0xFFFFFF) or 0x30000000)
            fill(PAD, y + 9, PAD + maxOf(1, (barW * recovery).toInt()), y + 10, if (ready) GREEN else mask.colour)
            y += ROW_H
        }
        return WIDTH to height
    }

    private fun seconds(value: Float) = if (value < 10f) "%.1f".format(value) else "%.0f".format(value)
}
