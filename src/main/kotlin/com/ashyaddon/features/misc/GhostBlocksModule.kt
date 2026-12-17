package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.GhostBlocks
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting.Companion.isDown
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.BlockUpdateEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult

object GhostBlocksModule : Module(
    name = "(A) Ghost Blocks",
    category = Categories.MISC,
    description = "Hides the blocks you look at so you can see through them, like the 1.8.9 feature."
) {
    private val hideKey by KeybindSetting("Key", InputConstants.getKey("key.keyboard.g"), desc = "Hold to hide the blocks you're looking at. Right click one to bring it back.")
    private val range by NumberSetting("Range", 4, 1..6, 1, desc = "How many blocks deep the hiding goes.", unit = " blocks")

    // ray march step along the look vector
    private const val STEP = 0.2

    init {
        on<TickEvent.End> {
            val self = mc.player ?: return@on
            if (mc.gui.screen() != null || !hideKey.isDown()) return@on
            val eye = self.eyePosition
            val look = self.getViewVector(1f)
            val at = BlockPos.MutableBlockPos()
            var last = Long.MIN_VALUE
            var along = 0.0
            while (along <= range) {
                val point = eye.add(look.scale(along))
                along += STEP
                at.set(point.x, point.y, point.z)
                if (at.asLong() == last) continue
                last = at.asLong()
                if (GhostBlocks.isGhost(at)) continue
                val refusal = GhostBlocks.refusal(level, at)
                if (refusal != null) {
                    if (refusal != "air") break
                    continue
                }
                GhostBlocks.hide(level, at)
            }
        }

        on<BlockUpdateEvent> { GhostBlocks.confirmed(pos) }

        on<WorldChangeEvent> { GhostBlocks.forget() }

        UseBlockCallback.EVENT.register { player, level, _, hit ->
            if (!enabled || !level.isClientSide || player !== mc.player || !GhostBlocks.any()) return@register InteractionResult.PASS
            val clientLevel = mc.level ?: return@register InteractionResult.PASS
            val restored = Direction.entries.count { GhostBlocks.restore(clientLevel, hit.blockPos.relative(it)) } +
                if (GhostBlocks.restore(clientLevel, hit.blockPos)) 1 else 0
            if (restored > 0) InteractionResult.SUCCESS else InteractionResult.PASS
        }
    }

    override fun onDisable() {
        super.onDisable()
        GhostBlocks.restoreAll()
    }
}
