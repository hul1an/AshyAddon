package com.ashyaddon.features.slayer

import com.ashyaddon.utils.SlayerBoss
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.hypot

/** Vampires still after us with the boss up. One hit makes the server notice the fight and call them off, but it has to land. */
internal class Chasers {
    // ticks each one has spent coming at us
    private val chase = HashMap<Int, Int>()
    private val swung = HashSet<Int>()

    /** The closest one to hit, if any. */
    var nearest: Entity? = null
        private set

    private var boss: Entity? = null
    private var told = -1

    fun reset() {
        chase.clear()
        swung.clear()
        nearest = null
        boss = null
        told = -1
    }

    fun tick(self: LocalPlayer, boss: Entity?) {
        this.boss = boss
        val around = around(self)
        chase.keys.retainAll(around.mapTo(HashSet()) { it.id })
        for (one in around) {
            // red from our hit, so the server took it
            if ((one as? LivingEntity)?.let { it.hurtTime > 0 } == true && swung.remove(one.id)) {
                chase[one.id] = -AGAIN_TICKS
                told = -1
                FightLog.say("[Vampire Macro] Hit vampire ${one.id}, so it should let go")
                continue
            }
            val old = chase[one.id] ?: 0
            chase[one.id] = when {
                closing(one, self) -> minOf(old + 1, SURE_TICKS)
                // it stops once it has caught up
                old <= 0 || one.distanceTo(self) < CAUGHT_UP -> old
                else -> old - 1
            }
        }
        nearest = around.filter { chase.getValue(it.id) >= CHASE_TICKS && flat(it.position(), self.position()) <= HIT_FROM && self.hasLineOfSight(it) }
            .minByOrNull { flat(it.position(), self.position()) }
        nearest?.let {
            if (it.id != told) FightLog.say("[Vampire Macro] Vampire ${it.id} is after us")
            told = it.id
        }
    }

    /** An attack that really went out; Nebula's stake swap takes the click and sends none. */
    fun attacked(id: Int) {
        if (id == nearest?.id) swung.add(id)
    }

    /** One that's already next to us stands still and hits, so the way we get thrown gives it away. [bossHits] is whether it could be the boss too. */
    fun knocked(self: LocalPlayer, push: Vec3, bossHits: Boolean) {
        val strength = hypot(push.x, push.z)
        if (strength < PUSHED) return
        val from = (around(self) + listOfNotNull(boss.takeIf { bossHits })).filter {
            val dx = self.x - it.x
            val dz = self.z - it.z
            val away = hypot(dx, dz)
            away <= ARMS && (away < 1.0 || dx * push.x + dz * push.z > STRAIGHT_AT * strength * away)
        }.minByOrNull { flat(it.position(), self.position()) } ?: return
        if (from !== boss) chase[from.id] = SURE_TICKS
    }

    private fun around(self: LocalPlayer) =
        vampires(self, AABB.ofSize(self.position(), NEAR * 2, HEIGHT, NEAR * 2), boss).distinctBy { it.id }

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
        // past reach, so the aim is there by the time it is
        const val HIT_FROM = 5.0
        const val CAUGHT_UP = 2.0
        const val CHASE_TICKS = 10
        const val AGAIN_TICKS = 20
        // how long one we're sure of can be away before it's let go
        const val SURE_TICKS = 40
        const val PUSHED = 0.2
        const val ARMS = 4.0
        const val WALKING = 0.03
        // cosine of how far off us it can be heading
        const val STRAIGHT_AT = 0.7
    }
}

private val VAMPIRE = Regex("\\b(Thrall|Fledgling|Vampire)\\b(?! 0/)", RegexOption.IGNORE_CASE)

/** The living vampires whose name tags are in [around], without Splatters: those are best left alone. */
internal fun vampires(self: LocalPlayer, around: AABB, boss: Entity?) =
    self.level().getEntities(self, around) { VAMPIRE.containsMatchIn(SlayerBoss.nametagText(it).orEmpty()) }.mapNotNull { bodyUnder(it, boss) }
