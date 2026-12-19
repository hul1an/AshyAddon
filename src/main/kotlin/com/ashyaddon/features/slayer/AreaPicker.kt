package com.ashyaddon.features.slayer

import com.ashyaddon.utils.SlayerBoss
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** Picks which saved area to spawn the boss in, keeping out of ones with other players or their bosses. */
internal class AreaPicker {
    private val crowdedSince = HashMap<String, Long>()
    private val busyAt = HashMap<String, Long>()
    private val failed = HashSet<String>()
    var current: String? = null
        private set

    /** For the next quest: every area gets another chance. */
    fun reset() {
        failed.clear()
        current = null
    }

    /** Who was where doesn't hold in another lobby. */
    fun newLobby() {
        crowdedSince.clear()
        busyAt.clear()
        current = null
    }

    /** We couldn't get to it. */
    fun fail(name: String) {
        failed += name
        current = null
    }

    fun any(areas: Map<String, Vec3>) = areas.keys.any { it !in failed }

    fun pick(self: LocalPlayer, areas: Map<String, Vec3>): String? {
        val now = System.currentTimeMillis()
        for ((name, spot) in areas) {
            // players further off than this aren't sent to us, so it keeps what it last saw
            if (self.position().distanceTo(spot) > SEEN_FROM) continue
            if (!occupied(self, spot)) {
                crowdedSince -= name
                busyAt -= name
            } else if (now - crowdedSince.getOrPut(name) { now } > PASSING_MS) busyAt[name] = now
        }
        val open = areas.filterKeys { it !in failed }
        val free = open.filterKeys { now - (busyAt[it] ?: 0L) > RECHECK_MS }
        if (current !in free) current = free.minByOrNull { self.position().distanceToSqr(it.value) }?.key
            ?: current?.takeIf { it in open } ?: open.minByOrNull { self.position().distanceToSqr(it.value) }?.key
        return current
    }

    private fun occupied(self: LocalPlayer, spot: Vec3) = self.level()
        .getEntities(self, AABB.ofSize(spot, REACH * 2, 8.0, REACH * 2)) { (isRealPlayer(it) || SlayerBoss.bloodfiendBody(it)) && inArea(it, spot, REACH) }.isNotEmpty()

    private companion object {
        const val REACH = 12.0
        const val SEEN_FROM = 32.0
        // someone just walking through doesn't count
        const val PASSING_MS = 2000L
        const val RECHECK_MS = 60_000L
    }
}
