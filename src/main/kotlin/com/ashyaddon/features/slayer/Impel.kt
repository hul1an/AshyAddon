package com.ashyaddon.features.slayer

import com.ashyaddon.utils.SmoothAim
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.noControlCodes
import net.minecraft.client.KeyMapping
import net.minecraft.client.player.ClientInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.player.Input
import kotlin.math.abs
import kotlin.random.Random

/** Does what Impel orders. A jump or sneak waits for a moment where it doesn't cost us, as long as the order has time for that. */
internal class Impel(private val aim: SmoothAim, private val handsFull: () -> Boolean) {
    private var order: String? = null
    private var readyAt = 0L
    private var deadline = 0L
    private var doneAt = 0L
    private var jump = false
    private var sneakUntil = 0L

    /** Looking up or down for it, so the crosshair isn't on anything. */
    val looking get() = aim.tilt != null

    fun drop() {
        order = null
        aim.tilt = null
        jump = false
        sneakUntil = 0
    }

    /** [clear] says if no claws come between two times: they knock us further in the air. [spare] is how long we can afford to be slow. */
    fun tick(self: LocalPlayer, spare: Long, clear: (Long, Long) -> Boolean) {
        val now = System.currentTimeMillis()
        jump = false
        val shown = shown()
        if (shown == null) {
            order = null
            aim.tilt = null
            return
        }
        val (what, left) = shown
        if (what != order) {
            order = what
            aim.tilt = null
            doneAt = 0
            readyAt = now + Random.nextLong(60, 130)
        }
        deadline = now + left - ping - MARGIN_MS
        // it stays up until the server has heard; after that it didn't count
        if (now < readyAt || doneAt > 0 && now - doneAt < ping + AGAIN_MS) return
        when (what) {
            "JUMP" -> if (self.onGround() && (clear(now, now + AIR_MS) || now > deadline)) {
                jump = true
                done(what, now)
            }
            "SNEAK" -> if (spare > SNEAK_MS && clear(now, now + SNEAK_MS) || now > deadline) {
                sneakUntil = now + SNEAK_MS
                done(what, now)
            }
            else -> {
                val pitch = if (what == "CLICK UP") -FAR else FAR
                aim.tilt = pitch
                if (abs(self.xRot - pitch) > NEAR || handsFull() || mc.options.keyUse.isDown) return
                // left clicks often don't count for it
                KeyMapping.click(mc.options.keyUse.key)
                aim.tilt = null
                done(what, now)
            }
        }
    }

    private fun done(what: String, now: Long) {
        FightLog.say("[Vampire Macro] Impel $what ${if (doneAt > 0) "again" else "done"}, ${deadline + MARGIN_MS - now}ms to spare")
        doneAt = now
    }

    fun steer(input: ClientInput) {
        val sneak = System.currentTimeMillis() < sneakUntil
        if (!jump && !sneak) return
        val keys = input.keyPresses
        input.keyPresses = Input(keys.forward, keys.backward, keys.left, keys.right, keys.jump || jump, keys.shift || sneak, keys.sprint)
    }

    /** The order on screen and the milliseconds it has left. */
    private fun shown(): Pair<String, Long>? {
        if (!impelled()) return null
        val hud = mc.gui.hud
        val found = ORDER.find("${hud.title?.string.orEmpty()} ${hud.subtitle?.string.orEmpty()}".noControlCodes) ?: return null
        return found.groupValues[1] to (found.groupValues[2].toDouble() * 1000).toLong()
    }

    private companion object {
        val ORDER = Regex("(CLICK UP|CLICK DOWN|JUMP|SNEAK) ([\\d.]+)s")
        const val MARGIN_MS = 350L
        const val AGAIN_MS = 250L
        const val AIR_MS = 600L
        const val SNEAK_MS = 200L
        const val FAR = 89f
        const val NEAR = 4f
    }
}
