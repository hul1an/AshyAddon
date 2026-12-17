package com.ashyaddon.features.macros

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.InvActions
import com.ashyaddon.utils.ServerClock
import com.ashyaddon.utils.SuperpairsSolver
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.SetSlotEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.ServerUtils
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ContainerInput
import kotlin.math.ceil

/**
 * Chronomatron is learned from slot updates (a slot lights with foil, then goes dark), Ultrasequencer from the
 * numbered items shown at the start of each round, Superpairs by remembering every card it has seen.
 */
object AutoExperiment : Module(
    name = "(A) Auto Experiment",
    category = Categories.MACROS,
    description = "Plays the enchanting experiments for you."
) {
    private val autoChronomatron by BooleanSetting("Auto Chronomatron", true, desc = "Plays the Chronomatron experiment for you.")
    private val autoUltrasequencer by BooleanSetting("Auto Ultrasequencer", true, desc = "Plays the Ultrasequencer experiment for you.")
    private val autoSuperpairs by BooleanSetting("Auto Superpairs", true, desc = "Plays the Superpairs matching game for you.")
    private val stopAtMaxBonus by BooleanSetting("Stop At Max Bonus Clicks", true, desc = "Stops once the bonus rounds are done.")
    private val serums by NumberSetting("Serums Consumed", 0, 0..3, 1, desc = "How many serums you've used. This changes how many rounds there are.")
    private val clickDelay by NumberSetting("Click Delay", 150, 50..250, 1, desc = "Minimum time between clicks. Raise it if you have high ping or the server is lagging.", unit = "ms")

    private const val INSTRUCTION_SLOT = 49
    private const val REMEMBER = "Remember the pattern!"
    private const val TIMER = "Timer: "
    private const val METAPHYSICAL = "(Metaphysical)"
    private val SINGLE_ROW = listOf("(High)", "(Grand)", "(Supreme)")
    private const val CHRONO_FIRST = 17
    private const val CHRONO_LAST = 34
    private const val CHRONO_LAST_SHORT = 25
    private const val ULTRA_FIRST = 9
    private const val ULTRA_LAST = 44
    private const val CHRONO_MAX_CHAIN = 15
    private const val ULTRA_MAX_SERIES = 20

    private enum class State { REMEMBER, WAIT, SHOW, STOPPED, END }

    private val chronoSlots = ArrayList<Int>()
    private val ultraCounts = LinkedHashMap<Int, Int>()
    private val superpairs = SuperpairsSolver()
    private var chronoState = State.REMEMBER
    private var ultraState = State.REMEMBER
    private var chronoChainIndex = 0
    private var chronoCurrentSlot = 0
    private var chronoNextClick = 0
    private var ultraNextSlot = -1
    private var nextClickTime = 0L
    private var lastClickTime = 0L
    private var pausedForLag = false
    private var lastSyncId = -1
    private var lastTitle = ""

    init {
        on<TickStartEvent> {
            val self = mc.player
            val screen = mc.gui.screen()
            val container = self?.containerMenu as? ChestMenu
            if (screen == null || container == null) return@on reset()
            val title = screen.title.string
            remember(title, container.containerId)
            val tps = ServerClock.tps(2000L)
            val stall = if (tps > 0.0) maxOf(150.0, 2500.0 / tps) else 150.0
            if (ServerClock.pinging() && ServerClock.msSinceTick() > stall) {
                pausedForLag = true
                return@on
            }
            if (pausedForLag) {
                nextClickTime = System.currentTimeMillis() + adaptiveClickDelay()
                pausedForLag = false
            }
            when {
                autoChronomatron && title.startsWith("Chronomatron (") -> tickChronomatron(container)
                autoUltrasequencer && title.startsWith("Ultrasequencer (") -> tickUltrasequencer(container)
                autoSuperpairs && title.startsWith("Superpairs (") -> tickSuperpairs(container)
                else -> reset()
            }
        }

        on<SetSlotEvent> {
            val self = mc.player ?: return@on
            val screen = mc.gui.screen() ?: return@on
            if (menu !== self.containerMenu || !autoChronomatron) return@on
            val title = screen.title.string
            if (!title.startsWith("Chronomatron (")) return@on
            remember(title, menu.containerId)
            val lastSlot = if (SINGLE_ROW.any { title.endsWith(it) }) CHRONO_LAST_SHORT else CHRONO_LAST
            if (slotIndex == INSTRUCTION_SLOT) onInstruction(itemStack.hoverName.string)
            else if (slotIndex in CHRONO_FIRST..lastSlot) recordSlot(slotIndex, itemStack.hasFoil())
        }
    }

    private fun recordSlot(slot: Int, foil: Boolean) {
        if (chronoState != State.REMEMBER) return
        if (chronoCurrentSlot == 0) {
            if (!foil) return
            if (chronoChainIndex < chronoSlots.size) {
                if (chronoSlots[chronoChainIndex] == slot) chronoChainIndex++
            } else {
                chronoSlots.add(slot)
                chronoState = State.WAIT
            }
            chronoCurrentSlot = slot
        } else if (chronoCurrentSlot == slot && !foil) chronoCurrentSlot = 0
    }

    private fun remember(title: String, containerId: Int) {
        if (containerId == lastSyncId && title == lastTitle) return
        reset()
        lastSyncId = containerId
        lastTitle = title
    }

    private fun tickChronomatron(container: ChestMenu) {
        val instruction = slotName(container, INSTRUCTION_SLOT)
        when (chronoState) {
            State.WAIT -> if (instruction.startsWith(TIMER)) startClicking { chronoState = State.SHOW }
            State.SHOW -> if (instruction.startsWith(TIMER)) clickChronomatron(container)
            State.END -> endOfRound(instruction, ::startNextChronomatronRound, ::resetChronomatron)
            else -> {}
        }
    }

    private fun onInstruction(instruction: String) {
        when (chronoState) {
            State.WAIT -> if (instruction.startsWith(TIMER)) startClicking { chronoState = State.SHOW }
            State.END -> endOfRound(instruction, ::startNextChronomatronRound, ::resetChronomatron)
            else -> {}
        }
    }

    private fun endOfRound(instruction: String, next: () -> Unit, giveUp: () -> Unit) {
        if (instruction.startsWith(TIMER)) return
        if (instruction == REMEMBER) next() else giveUp()
    }

    private fun clickChronomatron(container: ChestMenu) {
        if (chronoNextClick >= chronoSlots.size || !readyToClick()) return
        val slot = chronoSlots[chronoNextClick]
        if (slot !in container.slots.indices) return resetChronomatron()
        click(container, slot)
        if (++chronoNextClick < chronoSlots.size) return
        if (chronoSlots.size >= stopAt(CHRONO_MAX_CHAIN, 12, 9)) stopExperiment() else chronoState = State.END
    }

    private fun startClicking(set: () -> Unit) {
        set()
        scheduleNextClick()
    }

    private fun startNextChronomatronRound() {
        chronoChainIndex = 0
        chronoCurrentSlot = 0
        chronoNextClick = 0
        chronoState = State.REMEMBER
    }

    private fun resetChronomatron() {
        chronoSlots.clear()
        startNextChronomatronRound()
    }

    private fun tickUltrasequencer(container: ChestMenu) {
        val instruction = slotName(container, INSTRUCTION_SLOT)
        when (ultraState) {
            State.REMEMBER ->
                if (instruction == REMEMBER) rememberUltrasequencer(container)
                else if (instruction.startsWith(TIMER) && ultraNextSlot != -1) startClicking { ultraState = State.SHOW }
            State.SHOW -> if (instruction.startsWith(TIMER)) clickUltrasequencer(container)
            State.END -> endOfRound(instruction, ::resetUltrasequencer, ::reset)
            else -> {}
        }
    }

    private fun rememberUltrasequencer(container: ChestMenu) {
        ultraCounts.clear()
        ultraNextSlot = -1
        for (slot in ULTRA_FIRST..ULTRA_LAST) {
            if (slot !in container.slots.indices) continue
            val stack = container.getSlot(slot).item
            val name = stack.hoverName.string
            if (name.isEmpty() || !name.all { it.isDigit() }) continue
            ultraCounts[slot] = stack.count
            if (name == "1") ultraNextSlot = slot
        }
    }

    private fun clickUltrasequencer(container: ChestMenu) {
        if (ultraNextSlot == -1 || !readyToClick()) return
        click(container, ultraNextSlot)
        val wanted = (ultraCounts[ultraNextSlot] ?: 0) + 1
        ultraNextSlot = ultraCounts.entries.firstOrNull { it.value == wanted }?.key ?: -1
        if (ultraNextSlot != -1) return
        if (ultraCounts.size >= stopAt(ULTRA_MAX_SERIES, 9, 7)) stopExperiment() else ultraState = State.END
    }

    private fun resetUltrasequencer() {
        ultraCounts.clear()
        ultraState = State.REMEMBER
        ultraNextSlot = -1
    }

    private fun tickSuperpairs(container: ChestMenu) {
        val interior = minOf(container.rowCount * 9, container.slots.size)
        val area = LinkedHashMap<Int, String>()
        for (slot in 0 until maxOf(0, interior - 9)) {
            val stack = container.getSlot(slot).item
            if (!stack.isEmpty) area[slot] = stack.hoverName.string
        }
        val back = SuperpairsSolver.cardBack(area) ?: return
        val faceDown = LinkedHashSet<Int>()
        for ((slot, name) in area) if (name == back) faceDown.add(slot) else superpairs.reveal(slot, name)
        val turn = superpairs.turn()
        if (turn.size >= 2) {
            val firstDown = turn[0] in faceDown
            val secondDown = turn[1] in faceDown
            if (firstDown && secondDown) superpairs.endTurn()
            else if (!firstDown && !secondDown) {
                superpairs.markSolved(turn[0], turn[1])
                superpairs.endTurn()
            }
            return
        }
        if (turn.size == 1 && turn[0] in faceDown) return
        if (!readyToClick()) return
        val slot = superpairs.nextClick(faceDown)
        if (slot == -1) return
        click(container, slot)
        superpairs.clicked(slot)
    }

    private fun click(container: ChestMenu, slot: Int) {
        if (mc.gameMode == null) return
        InvActions.clickRaw(container.containerId, slot, ContainerInput.PICKUP)
        scheduleNextClick()
    }

    private fun stopExperiment() {
        chronoState = State.STOPPED
        ultraState = State.STOPPED
        mc.gui.screen()?.onClose()
    }

    private fun readyToClick(): Boolean {
        val now = System.currentTimeMillis()
        return now >= nextClickTime && (lastClickTime == 0L || now - lastClickTime >= adaptiveClickDelay())
    }

    /** Never faster than the ping round trip or two server ticks at the current TPS. */
    private fun adaptiveClickDelay(): Long {
        var delay = clickDelay.toLong()
        val ping = ServerUtils.currentPing
        if (ping > 0) delay = maxOf(delay, ping + 50L)
        val tps = ServerClock.tps(2000L)
        if (tps > 0.0) delay = maxOf(delay, ceil(2000.0 / tps).toLong())
        return delay
    }

    private fun scheduleNextClick() {
        lastClickTime = System.currentTimeMillis()
        nextClickTime = lastClickTime + adaptiveClickDelay()
    }

    private fun reset() {
        resetChronomatron()
        resetUltrasequencer()
        superpairs.reset()
        nextClickTime = 0L
        lastClickTime = 0L
        pausedForLag = false
        lastSyncId = -1
        lastTitle = ""
    }

    private fun stopAt(max: Int, meta: Int, normal: Int): Int {
        if (!stopAtMaxBonus) return max
        return maxOf(1, (if (lastTitle.endsWith(METAPHYSICAL)) meta else normal) - serums)
    }

    private fun slotName(container: ChestMenu, slot: Int) = if (slot in container.slots.indices) container.getSlot(slot).item.hoverName.string else ""

    override fun onEnable() {
        super.onEnable()
        reset()
    }
}
