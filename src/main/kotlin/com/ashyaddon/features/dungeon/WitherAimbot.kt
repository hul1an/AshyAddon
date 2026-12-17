package com.ashyaddon.features.dungeon

import com.ashyaddon.events.MotionEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.ServerClock
import com.ashyaddon.utils.SilentAim
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import com.odtheking.odin.utils.skyblock.dungeon.M7Phases
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.boss.wither.WitherBoss
import net.minecraft.world.item.component.SwingAnimation

/** Swings only once the server has seen us facing the boss, so every swing lands. */
object WitherAimbot : Module(
    name = "(A) Wither Aimbot",
    category = Category.BOSS,
    description = "Aims at the selected floor seven wither bosses."
) {
    private val autoHit by BooleanSetting("Auto Hit", false, desc = "Swings your held item while aiming at the boss.")
    private val holdLeft by BooleanSetting("Hold Left Click", false, desc = "Only aims and swings while you hold left click.")
    private val maxor by BooleanSetting("Maxor", true, desc = "Aims at Maxor during his phase.")
    private val storm by BooleanSetting("Storm", true, desc = "Aims at Storm during his phase.")
    private val goldor by BooleanSetting("Goldor", true, desc = "Aims at Goldor during terminals and the core fight.")
    private val necron by BooleanSetting("Necron", true, desc = "Aims at Necron during his phase.")

    private const val SWING_GAP_TICKS = 2
    // a wither still spawning in has exactly this many invulnerable ticks
    private const val SPAWNING = 800

    private var targetId = -1
    private var lastSwingTick = -2L
    private var headingOnWire = false

    init {
        on<TickStartEvent> {
            val self = mc.player
            val level = mc.level
            if (self == null || level == null || mc.gui.screen() != null || !DungeonUtils.inBoss || !DungeonUtils.isFloor(7)) return@on releaseAim()
            if (holdLeft && !mc.options.keyAttack.isDown) return@on releaseAim()
            val selected = when (DungeonUtils.getF7Phase()) {
                M7Phases.P1 -> maxor
                M7Phases.P2 -> storm
                M7Phases.P3 -> goldor
                M7Phases.P4 -> necron
                else -> false
            }
            if (!selected) return@on releaseAim()
            val target = level.entitiesForRendering().filterIsInstance<WitherBoss>()
                .filter { it.isAlive && !it.isRemoved && !it.isInvisible && it.invulnerableTicks != SPAWNING }
                .minByOrNull { self.distanceToSqr(it) } ?: return@on releaseAim()
            if (targetId != target.id) {
                targetId = target.id
                headingOnWire = false
            }
            val eye = SilentAim.sentEye(self)
            val look = RotationUtils.look(eye, target.boundingBox.center)
            if (!SilentAim.setYielding(RotationUtils.continuous(self, look[0]), look[1], this@WitherAimbot)) {
                headingOnWire = false
                return@on
            }
            val serverTick = ServerClock.ticks
            val sentRay = eye.add(RotationUtils.dir(self.yRotLast, self.xRotLast).scale(128.0))
            val facing = target.boundingBox.inflate(0.25).clip(eye, sentRay).isPresent
            if (autoHit && headingOnWire && facing && serverTick - lastSwingTick >= SWING_GAP_TICKS) {
                self.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
                lastSwingTick = serverTick
            }
        }
        on<MotionEvent.Post> {
            if (SilentAim.heldBy(this@WitherAimbot)) headingOnWire = true
        }
        on<WorldChangeEvent> {
            releaseAim()
            lastSwingTick = -2
        }
    }

    override fun onEnable() {
        lastSwingTick = -2
        headingOnWire = false
        super.onEnable()
    }

    override fun onDisable() {
        releaseAim()
        super.onDisable()
    }

    private fun releaseAim() {
        val held = SilentAim.heldBy(this)
        SilentAim.release(this)
        val self = mc.player
        if (held && self != null) {
            val shift = RotationUtils.continuous(self, self.yRot) - self.yRot
            if (shift != 0f) {
                self.yRot += shift
                self.yRotO += shift
            }
        }
        targetId = -1
        headingOnWire = false
    }
}
