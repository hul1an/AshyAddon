package com.ashyaddon.features.skyblock

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.features.skyblock.LowballLookup.BankApi
import com.ashyaddon.features.skyblock.LowballLookup.Liquid
import com.ashyaddon.mixin.ChatComponentAccessor
import com.ashyaddon.utils.Coins
import com.ashyaddon.utils.ashyMessage
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.odtheking.odin.clickgui.settings.impl.ActionSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.clickSlot
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.multiplayer.chat.GuiMessage
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.roundToLong
import kotlin.random.Random

object LowballChecker : Module(
    name = "(A) Lowball Checker",
    category = Category.SKYBLOCK,
    description = "Checks the purse and bank of players advertising lowballs in all chat."
) {
    private var calledOutCount by NumberSetting("Callout count", 0, 0..Int.MAX_VALUE, 1, desc = "").hide()
    private val counter by ActionSetting("Called out", desc = "How many lowballers you've called out in all chat.") {
        ashyMessage("You've called out $calledOutCount ${if (calledOutCount == 1) "lowballer" else "lowballers"}.")
    }

    private enum class Gap { HONEST, SHORT, BANK_HIDDEN }

    private class Ad(val line: Component, val text: String, val name: String, val claim: Double)
    private class Callout(val name: String, val claim: Double, val liquid: Double, val gap: Gap)

    private const val KEEP_MS = 300_000L
    private const val SEARCH = 100
    private const val VISIT_WAIT_MS = 8_000L
    private const val REFUSED_REPEAT = "You cannot say the same message twice!"
    private const val GREEN = 0x55FF55
    private const val RED = 0xFF5555
    private const val YELLOW = 0xFFFF55
    private const val GREY = 0xAAAAAA

    // [287] ❤ [MVP+] Name: message
    private val ALL_CHAT = Regex("^(?:\\[\\d+] )?(?:\\S )?(?:\\[[^]]+] )?(\\w{1,16}): (.+)$")
    private val MENTION = Regex("(?i)\\b(?:lowball(?:ing|er)?|lb(?:ing)?)\\b")
    private val AMOUNT = Regex("(?i)(\\d+(?:[.,]\\d+)?)\\s*(b|bil|billion|m|mil|mill|million|k)\\b")
    private val NAME = Regex("\\w{1,16}")

    private val CALLOUTS = mapOf(
        Gap.SHORT to listOf(
            "{name} says they're lowballing {claim} but only has {liquid} liquid ({percent})",
            "{name} lowballing {claim}? purse and bank add up to {liquid}",
            "heads up, {name} is {short} short of the {claim} they're advertising",
            "{name}'s {claim} lowball is really {liquid} ({percent} of it)",
        ),
        Gap.BANK_HIDDEN to listOf(
            "{name} says {claim} but only {liquid} shows, bank API off",
            "{name} advertises {claim}, {liquid} visible with their bank API hidden",
        ),
    )

    private val known = HashMap<String, Liquid>()
    private val waiting = HashMap<String, MutableList<Ad>>()
    private val arrived = ConcurrentLinkedQueue<Pair<String, Liquid>>()
    private val ready = ArrayList<Ad>()
    private val callouts = object : LinkedHashMap<Int, Callout>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Callout>?) = size > 64
    }
    private val calledOut = HashSet<Int>()
    private var nextCallout = 0
    private val sent = ArrayDeque<String>()
    private var lastCallout: Callout? = null
    private var lastCalloutAt = 0L
    private var retried = false
    private var tagged = false

    private var visiting: String? = null
    private var visitAskedAt = 0L
    private var visitClickAt = 0L
    private var visitSlot = -1

    init {
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommands.literal("ashylb")
                    .then(ClientCommands.literal("visit").then(ClientCommands.argument("name", StringArgumentType.word()).executes { visit(StringArgumentType.getString(it, "name")); 1 }))
                    .then(ClientCommands.literal("callout").then(ClientCommands.argument("id", IntegerArgumentType.integer(0)).executes { callOut(IntegerArgumentType.getInteger(it, "id")); 1 }))
            )
        }

        on<MessageEvent.Chat> {
            if (!LocationUtils.isInSkyblock) return@on
            val plain = message.noControlCodes.trim()
            if (plain == REFUSED_REPEAT) return@on refused()
            val line = ALL_CHAT.matchEntire(plain) ?: return@on
            val sender = line.groupValues[1]
            if (sender.equals(mc.player?.gameProfile?.name, true)) return@on
            val claim = claim(line.groupValues[2])
            if (claim <= 0.0) return@on
            val ad = Ad(component, component.string, sender, claim)
            val key = sender.lowercase(Locale.ROOT)
            val liquid = known[key]
            val needsBankApi = liquid != null && liquid.problem == null && liquid.api == BankApi.UNKNOWN && liquid.total < claim * 0.95
            if (liquid != null && !needsBankApi && System.currentTimeMillis() - liquid.at < KEEP_MS) return@on run { ready.add(ad) }
            waiting[key]?.let { return@on run { it.add(ad) } }
            waiting[key] = mutableListOf(ad)
            LowballLookup.pool.execute { arrived.add(key to LowballLookup.fetch(sender, claim)) }
        }

        on<TickStartEvent> {
            clickVisitButton()
            while (true) {
                val (key, liquid) = arrived.poll() ?: break
                if (liquid.keep) known[key] = liquid else known.remove(key)
                waiting.remove(key)?.forEach { tag(it, liquid) }
            }
            ready.forEach { tag(it, known[it.name.lowercase(Locale.ROOT)]) }
            ready.clear()
            if (known.size > 256) known.values.removeIf { System.currentTimeMillis() - it.at >= KEEP_MS }
            if (tagged) {
                tagged = false
                val chat = mc.gui.hud.chat
                val access = chat as Any as ChatComponentAccessor
                val scroll = access.`ashy$scroll`()
                chat.rescaleChat()
                access.`ashy$setScroll`(scroll)
            }
        }
    }

    override fun onDisable() {
        known.clear()
        waiting.clear()
        arrived.clear()
        ready.clear()
        super.onDisable()
    }

    /** The largest amount in a line that talks about lowballing, 0 if it doesn't. */
    private fun claim(message: String): Double {
        if (!MENTION.containsMatchIn(message)) return 0.0
        return AMOUNT.findAll(message).maxOfOrNull { match ->
            val number = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0
            number * when (match.groupValues[2].lowercase(Locale.ROOT).first()) {
                'b' -> 1e9
                'm' -> 1e6
                else -> 1e3
            }
        } ?: 0.0
    }

    private fun gap(total: Double, claim: Double, bankHidden: Boolean) = when {
        total >= claim * 0.95 -> Gap.HONEST
        bankHidden -> Gap.BANK_HIDDEN
        else -> Gap.SHORT
    }

    private fun tag(ad: Ad, liquid: Liquid?) {
        liquid ?: return
        val messages = (mc.gui.hud.chat as ChatComponentAccessor).`ashy$allMessages`()
        val end = minOf(messages.size, SEARCH)
        val found = (0 until end).firstOrNull { messages[it].content() === ad.line }
            ?: (0 until end).firstOrNull { messages[it].content().string == ad.text }
            ?: return
        val message = messages[found]
        messages[found] = GuiMessage(message.addedTime(), message.content().copy().append(label(ad, liquid)), message.signature(), message.source(), message.tag())
        tagged = true
    }

    private fun label(ad: Ad, liquid: Liquid): MutableComponent {
        liquid.problem?.let { return Component.literal(" [$it]").setStyle(Style.EMPTY.withColor(GREY)) }
        val total = liquid.total
        val gap = gap(total, ad.claim, liquid.bankHidden)
        val hover = StringBuilder("Purse ${Coins.format(liquid.purse)}")
        if (liquid.bankHidden) hover.append(" + personal bank ${Coins.format(liquid.bank)} = ${Coins.format(total)} showing, co-op bank hidden")
        else hover.append(" + bank ${Coins.format(liquid.bank)} = ${Coins.format(total)} liquid")
        hover.append("\nSays ${Coins.format(ad.claim)}")
        when {
            liquid.bankHidden -> hover.append("\nBank API is OFF: their co-op bank can't be seen, so this may not be a lie.")
            liquid.bank <= 0.0 -> hover.append(if (liquid.api == BankApi.ON) "\nBank API is on: their bank really is empty." else "\nBank reads 0: empty, or their bank API is off.")
            liquid.api == BankApi.ON -> hover.append("\nBank API is on: co-op and personal bank both counted.")
        }
        hover.append("\nProfile ${liquid.profile}, from SkyCrypt. Can be up to an hour old.")
        if (gap == Gap.HONEST) {
            hover.append("\n\nClick to visit their island.")
            return Component.literal(" [✔ ${Coins.format(total)} liquid]").setStyle(
                Style.EMPTY.withColor(GREEN).withHoverEvent(HoverEvent.ShowText(Component.literal(hover.toString())))
                    .withClickEvent(ClickEvent.RunCommand("/ashylb visit ${ad.name}"))
            )
        }
        val id = nextCallout++
        callouts[id] = Callout(ad.name, ad.claim, total, gap)
        hover.append("\n\nClick to call them out in all chat.")
        val text = if (gap == Gap.BANK_HIDDEN) " [? ${Coins.format(total)} showing, co-op bank hidden vs ${Coins.format(ad.claim)}]"
        else " [✘ ${Coins.format(total)} liquid vs ${Coins.format(ad.claim)}]"
        return Component.literal(text).setStyle(
            Style.EMPTY.withColor(if (gap == Gap.BANK_HIDDEN) YELLOW else RED).withHoverEvent(HoverEvent.ShowText(Component.literal(hover.toString())))
                .withClickEvent(ClickEvent.RunCommand("/ashylb callout $id"))
        )
    }

    private fun visit(name: String) {
        val connection = mc.connection ?: return
        if (!NAME.matches(name)) return
        visiting = name
        visitAskedAt = System.currentTimeMillis()
        visitSlot = -1
        connection.sendCommand("visit $name")
    }

    private fun clickVisitButton() {
        val name = visiting ?: return
        if (System.currentTimeMillis() - visitAskedAt > VISIT_WAIT_MS) return run { visiting = null }
        val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return
        val menu = screen.menu
        if (visitSlot < 0) {
            val own = menu.slots.size - 36
            val slot = (0 until own).firstOrNull { menu.getSlot(it).item.hoverName.string.noControlCodes == "Visit player island" } ?: return
            val lore = menu.getSlot(slot).item.get(DataComponents.LORE)?.lines().orEmpty()
            val word = Regex("(?i)(?<!\\w)${Regex.escape(name)}(?!\\w)")
            if (lore.none { word.containsMatchIn(it.string) }) return run { visiting = null }
            visitSlot = slot
            visitClickAt = System.currentTimeMillis() + Random.nextLong(180, 380)
            return
        }
        if (System.currentTimeMillis() < visitClickAt) return
        mc.player?.clickSlot(visitSlot)
        visitSlot = -1
        visiting = null
    }

    private fun callOut(id: Int) {
        val callout = callouts[id] ?: return ashyMessage("That check is too old to call out now.")
        if (!calledOut.add(id)) return ashyMessage("You already called ${callout.name} out for that one.")
        retried = false
        if (send(callout)) calledOutCount++
    }

    private fun send(callout: Callout): Boolean {
        val connection = mc.connection ?: return false
        val percent = "${(100.0 * callout.liquid / callout.claim).roundToLong()}%"
        val options = CALLOUTS[callout.gap].orEmpty().map {
            it.replace("{name}", callout.name).replace("{claim}", Coins.format(callout.claim)).replace("{liquid}", Coins.format(callout.liquid))
                .replace("{short}", Coins.format(callout.claim - callout.liquid)).replace("{percent}", percent)
        }.filter { it !in sent }
        val text = options.randomOrNull()?.take(253) ?: run {
            ashyMessage("Every callout for ${callout.name} was just used. Try again in a bit.")
            return false
        }
        connection.sendCommand("ac $text")
        sent.addLast(text)
        while (sent.size > 6) sent.removeFirst()
        lastCallout = callout
        lastCalloutAt = System.currentTimeMillis()
        return true
    }

    // Hypixel refuses a line it has just seen, so one retry with another wording
    private fun refused() {
        val callout = lastCallout ?: return
        if (System.currentTimeMillis() - lastCalloutAt > 3000) return
        lastCallout = null
        if (retried) {
            calledOutCount = (calledOutCount - 1).coerceAtLeast(0)
            ashyMessage("Hypixel wouldn't take that callout. Try again in a bit.")
            return
        }
        retried = true
        if (!send(callout)) calledOutCount = (calledOutCount - 1).coerceAtLeast(0)
    }
}
