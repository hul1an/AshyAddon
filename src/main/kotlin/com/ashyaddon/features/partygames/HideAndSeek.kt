package com.ashyaddon.features.partygames

import com.ashyaddon.Categories
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ScoreboardUtils
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.render.drawTracer
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs

/**
 * Hiders are disguised as props carried on armour stands, and props that are just scenery never move.
 * Ashfall's tracker was lost with the dump; this one boxes any stand it has seen move since it appeared.
 */
object HideAndSeek : Module(
    name = "(A) Hide and Seek",
    category = Categories.MISC,
    description = "Draws a box over the props that are really hiding players."
) {
    private val color by ColorSetting("Colour", Color(0xFF88CC7F.toInt()), true, desc = "The box colour drawn on a prop that has moved.")
    private val maxRange by NumberSetting("Max Range", 64.0, 16.0..128.0, 4.0, desc = "How far away a prop can be and still be boxed.", unit = "m")

    // two stands this close are one disguise drawn in parts
    private const val PAIR_GAP_SQ = 0.8464
    private const val PAIR_DY = 1.15
    // movement smaller than this is the stand settling, not a hider walking
    private const val MOVED = 0.05

    private val firstSeen = HashMap<UUID, Vec3>()
    private val moved = HashSet<UUID>()

    init {
        on<TickEvent.End> {
            if (!inHideAndSeek()) return@on reset()
            for (entity in level.entitiesForRendering()) {
                if (entity !is ArmorStand || entity.uuid in moved) continue
                val start = firstSeen.getOrPut(entity.uuid) { entity.position() }
                if (start.distanceToSqr(entity.position()) > MOVED * MOVED) moved.add(entity.uuid)
            }
        }

        on<RenderExtractEvent> {
            val self = mc.player ?: return@on
            val level = mc.level ?: return@on
            if (moved.isEmpty()) return@on
            val origin = self.eyePosition
            val found = level.getEntitiesOfClass(ArmorStand::class.java, self.boundingBox.inflate(maxRange + 2.0))
                .filter { it.isAlive && it.uuid in moved && origin.distanceToSqr(it.position()) <= maxRange * maxRange }
                .toMutableList()
            if (found.size > 1) resolveAdjacentPairs(found)
            for (stand in found) {
                drawStyledBox(stand.boundingBox.inflate(0.02), color, BoxStyle.OUTLINE, false)
                drawTracer(stand.boundingBox.center, color, false, 1.5f)
            }
        }

        on<WorldChangeEvent> { reset() }
    }

    private fun inHideAndSeek(): Boolean {
        val sidebar = ScoreboardUtils.plainSidebar().uppercase()
        return "HIDE AND SEEK" in sidebar || "PROP HUNT" in sidebar
    }

    /** Keeps one stand per cluster: the one wearing or holding the disguise, preferring a head item, then the highest. */
    private fun resolveAdjacentPairs(list: MutableList<ArmorStand>) {
        val visited = BooleanArray(list.size)
        val remove = HashSet<ArmorStand>()
        for (start in list.indices) {
            if (visited[start]) continue
            val cluster = ArrayList<ArmorStand>()
            val queue = ArrayDeque(listOf(start))
            visited[start] = true
            while (queue.isNotEmpty()) {
                val current = list[queue.removeFirst()]
                cluster.add(current)
                for (other in list.indices) {
                    if (!visited[other] && adjacent(current, list[other])) {
                        visited[other] = true
                        queue.add(other)
                    }
                }
            }
            if (cluster.size < 2) continue
            val winner = cluster.filter { disguiseScore(it) > 0 }
                .maxWithOrNull(compareBy<ArmorStand>({ disguiseScore(it) }, { !it.getItemBySlot(EquipmentSlot.HEAD).isEmpty }, { it.y }))
            remove.addAll(cluster.filter { it !== winner })
        }
        list.removeAll(remove)
    }

    private fun adjacent(a: ArmorStand, b: ArmorStand): Boolean {
        val dx = a.x - b.x
        val dz = a.z - b.z
        return dx * dx + dz * dz <= PAIR_GAP_SQ && abs(a.y - b.y) <= PAIR_DY
    }

    private fun disguiseScore(stand: ArmorStand) = EquipmentSlot.entries.count { !stand.getItemBySlot(it).isEmpty }

    private fun reset() {
        firstSeen.clear()
        moved.clear()
    }

    override fun onDisable() {
        super.onDisable()
        reset()
    }
}
