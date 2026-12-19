package com.ashyaddon.features.slayer

import com.ashyaddon.utils.SlayerBoss
import com.odtheking.odin.OdinMod
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import kotlin.math.hypot

/** Vampires still after us with the boss up. One hit makes the server notice the fight and call them off. */
internal class Chasers {
    // ticks each one has spent coming at us
    private val chase = HashMap<Int, Int>()

    /** The closest one to hit, if any. */
    var nearest: Entity? = null
        private set

    fun reset() {
        chase.clear()
        nearest = null
    }

    fun tick(self: LocalPlayer, boss: Entity?) {
        val around = vampires(self, AABB.ofSize(self.position(), NEAR * 2, HEIGHT, NEAR * 2), boss).distinctBy { it.id }
        chase.keys.retainAll(around.mapTo(HashSet()) { it.id })
        for (one in around) {
            val old = chase[one.id] ?: 0
            chase[one.id] = when {
                closing(one, self) -> old + 1
                // it stops once it has caught up
                old <= 0 || flat(one.position(), self.position()) < CAUGHT_UP -> old
                else -> old - 1
            }
        }
        nearest = around.filter { chase.getValue(it.id) >= CHASE_TICKS && flat(it.position(), self.position()) <= HIT_FROM && self.hasLineOfSight(it) }
            .minByOrNull { flat(it.position(), self.position()) }
    }

    /** It has to come at us for longer before it gets another. */
    fun hit(one: Entity) {
        if (one !== nearest) return
        chase[one.id] = -AGAIN_TICKS
        nearest = null
        OdinMod.logger.info("[Vampire Macro] Hit a vampire that was chasing us")
    }

    private fun closing(one: Entity, self: LocalPlayer): Boolean {
        val dx = one.x - one.xo
        val dz = one.z - one.zo
        val speed = hypot(dx, dz)
        if (speed < WALKING) return false
        val away = flat(one.position(), self.position())
        return dx * (self.x - one.x) + dz * (self.z - one.z) > STRAIGHT_AT * speed * away
    }

    private companion object {
        const val NEAR = 8.0
        const val HEIGHT = 8.0
        const val HIT_FROM = 4.0
        const val CAUGHT_UP = 2.0
        const val CHASE_TICKS = 10
        const val AGAIN_TICKS = 20
        const val WALKING = 0.03
        // cosine of how far off us it can be heading
        const val STRAIGHT_AT = 0.7
    }
}

private val VAMPIRE = Regex("\\b(Thrall|Fledgling|Vampire)\\b", RegexOption.IGNORE_CASE)

/** The vampires whose name tags are in [around], without Splatters: those are best left alone. */
internal fun vampires(self: LocalPlayer, around: AABB, boss: Entity?) =
    self.level().getEntities(self, around) { VAMPIRE.containsMatchIn(SlayerBoss.nametagText(it).orEmpty()) }.mapNotNull { bodyUnder(it, boss) }
