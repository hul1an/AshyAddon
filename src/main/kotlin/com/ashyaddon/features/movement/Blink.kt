package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ashyMessage
import com.ashyaddon.utils.blink.PacketBlink
import com.ashyaddon.utils.blink.TickBlink
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting.Companion.isDown
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import net.minecraft.client.gui.GuiGraphicsExtractor

object Blink : Module(
    name = "(A) Blink",
    category = Categories.MOVEMENT,
    description = "Saves up ticks while you stand still and spends them in one dash."
) {
    private enum class Mode(private val label: String) {
        ONE("Blink 1"), TWO("Blink 2"), NPC("Blink 1 Npc");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Blink Mode", Mode.ONE, desc = "Three ways to charge and use the dash. Npc holds your run and sends it when you let go of the key.")
    private val depth by NumberSetting("Blink Ticks", 20, 1..TickBlink.MAX_TICKS, 1, desc = "How much charge builds up while you stand still. More charge, longer dash.", unit = "t").withDependency { mode != Mode.TWO }
    private val settle by NumberSetting("Settle Ticks", 10, 0..26, 1, desc = "How long to wait after a big charge before you can dash.", unit = "t").withDependency { mode == Mode.ONE }
    private val packetCap by NumberSetting("Packet Charge Limit", 10, 5..13, 1, desc = "Caps how much charge Blink 2 can build up.", unit = "t").withDependency { mode == Mode.TWO }
    private val autoCharge by BooleanSetting("Auto Charge", true, desc = "Builds up charge whenever you stand still, with no key to hold.").withDependency { mode == Mode.ONE }
    private val blinkKey by KeybindSetting("Blink Key", InputConstants.UNKNOWN, desc = "Spends the charge and dashes. In Npc, hold it to run and let go to arrive.")
    private val chargeKey by KeybindSetting("Charge Toggle", InputConstants.UNKNOWN, desc = "Starts and stops charging by hand. In Npc, starts the run and sends it.").withDependency { mode != Mode.TWO }
    private val npcAtLimit by BooleanSetting("Let Go At Limit", true, desc = "In Npc, arrives on its own once your run is as long as the charge can carry.").withDependency { mode == Mode.NPC }
    private val rotationDesync by BooleanSetting("Rotation Desync", false, desc = "Lets you look around while you charge. Off, looking around drops the charge.").withDependency { mode == Mode.ONE }
    private val useRealInput by BooleanSetting("Use Real Input", true, desc = "Dashes the way you're walking instead of always straight forward.").withDependency { mode == Mode.ONE }
    private val forceSprint by BooleanSetting("Force Sprint", true, desc = "Dashes at sprint speed even from standing still. You keep sprinting after while you hold forward.").withDependency { mode == Mode.ONE }
    private val cooldown by NumberSetting("Blink Cooldown", 500, 0..10000, 50, desc = "How long to wait after a dash before another one is allowed.", unit = "ms").withDependency { mode != Mode.TWO }
    private val flushFirst by BooleanSetting("Flush Before Interactions", false, desc = "Spends the charge before you click something, so the click happens where you are.").withDependency { mode == Mode.ONE }
    private val autoStop by BooleanSetting("Auto Stop", true, desc = "Stops charging after a dash. With Auto Charge on, it starts again right away.").withDependency { mode == Mode.ONE }
    private val maxBlocks by NumberSetting("Max Blocks", 0.0, 0.0..24.0, 0.5, desc = "Caps how far one dash may carry you. Zero is no cap.", unit = "b").withDependency { mode == Mode.ONE }
    private val groundOnly by BooleanSetting("Ground Only", false, desc = "Only dashes while you are on the ground.").withDependency { mode == Mode.ONE }
    private val chainBursts by NumberSetting("Chain Bursts", 1, 1..4, 1, desc = "How many dashes in a row one press gives you.").withDependency { mode == Mode.ONE }
    private val chainGap by NumberSetting("Chain Gap", 1500, 0..5000, 50, desc = "How long to wait between those dashes.", unit = "ms").withDependency { mode == Mode.ONE && chainBursts > 1 }
    private val chainRecharge by BooleanSetting("Chain Recharge", true, desc = "Refills between the dashes of a chain.").withDependency { mode == Mode.ONE && chainBursts > 1 }
    private val messages by BooleanSetting("Chat Messages", true, desc = "Says in chat how many ticks each dash used and how many are left.")

    private val hud by HUD("Blink Charge", "Shows how much charge you have, as one number on screen.", example = { drawCharge("20") }) {
        if (enabled) drawCharge("${if (mode == Mode.TWO) PacketBlink.charge() else TickBlink.charge}")
    }

    private const val KEY_SETTLE_LIMIT = 40
    // a chain that can't recharge this long after its gap is given up
    private const val CHAIN_PATIENCE_MS = 5000L

    private var running: Mode? = null
    private var manualCharging = false
    private var blinkDown = false
    private var chargeDown = false
    // ticks the press has waited for a big charge to settle, -1 when nothing waits
    private var keySettle = -1
    private var keySettleFrom = 0
    private var npcHold = false
    private var npcLettingGo = false
    private var chainLeft = 0
    private var chainAt = 0L

    init {
        on<TickStartEvent> {
            configure()
            if (mc.player == null || mc.gui.screen() != null) {
                blinkDown = false
                chargeDown = false
                keySettle = -1
                if (npcHold) npcLetGo()
            }
            if (mode != Mode.TWO) arm()
        }

        on<WorldChangeEvent> {
            keySettle = -1
            npcHold = false
            npcLettingGo = false
            chainLeft = 0
        }
    }

    override fun onEnable() {
        super.onEnable()
        running = null
    }

    override fun onDisable() {
        putAway()
        running = null
        manualCharging = false
        super.onDisable()
    }

    private fun putAway() {
        keySettle = -1
        npcHold = false
        npcLettingGo = false
        chainLeft = 0
        PacketBlink.release()
        TickBlink.settle()
        TickBlink.stop()
        TickBlink.reset()
        TickBlink.setNpc(false)
    }

    private fun configure() {
        if (running != mode) {
            if (running != null) putAway()
            running = mode
        }
        PacketBlink.chargeLimit = packetCap
        val npc = mode == Mode.NPC
        TickBlink.messages = messages
        TickBlink.setNpc(npc)
        TickBlink.rotationDesync = !npc && rotationDesync
        TickBlink.useRealInput = useRealInput
        TickBlink.forceSprint = forceSprint
        TickBlink.settleTicks = settle
        if (TickBlink.maxCharge != depth) TickBlink.maxCharge = depth
        TickBlink.cooldownMs = cooldown
        TickBlink.flushBeforeInteractions = !npc && flushFirst
        TickBlink.autoStop = !npc && autoStop
        TickBlink.maxBlocks = maxBlocks
        TickBlink.groundOnly = groundOnly
        if (mode == Mode.TWO) PacketBlink.hold()
    }

    private fun arm() {
        if (if (mode == Mode.NPC) npcHold || npcLettingGo else autoCharge || manualCharging) TickBlink.start() else TickBlink.stop()
    }

    /** Runs where the game reads its own keys, so the dash goes out where a click would. */
    @JvmStatic
    fun onKeybinds() {
        if (!enabled || mc.player == null || running != mode) return
        val blink = blinkKey.isDown()
        val charge = chargeKey.isDown()
        when (mode) {
            Mode.NPC -> npcKeys(blink, charge)
            Mode.TWO -> if (blink && !blinkDown) TickBlink.sayUsed(PacketBlink.blink(), 0)
            Mode.ONE -> {
                if (keySettle >= 0) keySettleTick()
                if (blink && !blinkDown) press()
                if (charge && !chargeDown) {
                    manualCharging = !manualCharging
                    say(if (manualCharging) "Charging." else "Charging paused.")
                }
                if (chainLeft > 0) chain()
            }
        }
        blinkDown = blink
        chargeDown = charge
    }

    private fun press() {
        if (!TickBlink.serverIsListening()) return say("Just joined. Blink is ready in a moment.")
        if (keySettle >= 0) return
        if (TickBlink.settled()) return spend()
        keySettle = 0
        keySettleFrom = TickBlink.charge
    }

    private fun keySettleTick() {
        if (TickBlink.charge < keySettleFrom || ++keySettle > KEY_SETTLE_LIMIT) {
            keySettle = -1
            say("Blink cancelled, press again.")
        } else if (TickBlink.settled()) {
            keySettle = -1
            spend()
        }
    }

    private fun spend() {
        chainLeft = chainBursts
        chainAt = 0
        if (chainBursts > 1) chain() else {
            chainLeft = 0
            TickBlink.dash()
        }
    }

    private fun chain() {
        val now = System.currentTimeMillis()
        val perBurst = if (chainRecharge) depth else maxOf(1, depth / chainBursts)
        if (now < chainAt) return
        if (chainAt != 0L && now - chainAt > CHAIN_PATIENCE_MS) {
            chainLeft = 0
            return
        }
        // the first dash goes with whatever is charged
        if (chainAt != 0L && chainRecharge && TickBlink.charge < perBurst || !TickBlink.settled()) return
        TickBlink.dashCap = perBurst
        val used = TickBlink.dash()
        TickBlink.dashCap = 0
        chainLeft = if (used == 0) 0 else chainLeft - 1
        chainAt = now + chainGap
    }

    private fun npcKeys(blink: Boolean, charge: Boolean) {
        if (npcLettingGo) npcFlush()
        if (npcHold && npcAtLimit && TickBlink.runLength() >= depth) npcLetGo()
        if (blink && !blinkDown) {
            if (TickBlink.serverIsListening()) npcRun() else say("Just joined. Blink is ready in a moment.")
        } else if (!blink && blinkDown && npcHold) npcLetGo()
        if (charge && !chargeDown) if (npcHold || TickBlink.runHolding()) npcLetGo() else npcRun()
    }

    private fun npcRun() {
        npcHold = true
        TickBlink.start()
    }

    private fun npcLetGo() {
        npcHold = false
        npcLettingGo = true
        npcFlush()
    }

    private fun npcFlush() {
        TickBlink.releaseRun()
        if (TickBlink.runHolding()) return
        npcLettingGo = false
        TickBlink.stop()
    }

    private fun say(message: String) {
        if (messages) ashyMessage(message)
    }

    private fun GuiGraphicsExtractor.drawCharge(count: String): Pair<Int, Int> {
        val width = maxOf(mc.font.width(count), 12) + 12
        roundedRect(0, 0, width, 20, 0xB0101010.toInt(), 4f)
        text("§l$count", (width - mc.font.width("§l$count")) / 2 + 1, 6)
        return width to 20
    }
}
