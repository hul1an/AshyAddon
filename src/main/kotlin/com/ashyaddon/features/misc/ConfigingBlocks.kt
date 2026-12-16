package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ashyMessage
import com.mojang.brigadier.arguments.StringArgumentType
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.event.player.AttackBlockCallback
import net.fabricmc.fabric.api.event.player.AttackEntityCallback
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.item.FallingBlockEntity
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FallingBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import java.util.IdentityHashMap

/** Client-side blocks for planning builds. `/cb select <block>` picks one, `/cb em` toggles edit mode. */
object ConfigingBlocks : Module(
    name = "Configing Blocks",
    category = Categories.MISC,
    description = "Place client sided blocks down. /cb select <block>, then /cb em for edit mode."
) {
    private const val CAP = 4096
    private val placed = LinkedHashMap<BlockPos, BlockState>()
    private val falling = IdentityHashMap<FallingBlockEntity, BlockState>()
    private var selected: Block? = null
    private var editMode = false

    init {
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommandManager.literal("cb")
                    .executes { ashyMessage("Use /cb select <block> or /cb em."); 1 }
                    .then(ClientCommandManager.literal("em").executes {
                        if (!enabled) ashyMessage("Configing Blocks is off, select a block first.")
                        else {
                            editMode = !editMode
                            ashyMessage("Configing Blocks: edit mode ${if (editMode) "on" else "off"}.")
                        }
                        1
                    })
                    .then(ClientCommandManager.literal("select").then(
                        ClientCommandManager.argument("block", StringArgumentType.greedyString())
                            .suggests { _, builder -> BuiltInRegistries.BLOCK.keySet().forEach { builder.suggest(it.toString()) }; builder.buildFuture() }
                            .executes { select(StringArgumentType.getString(it, "block")); 1 }
                    ))
            )
        }

        UseBlockCallback.EVENT.register { player, level, _, hit ->
            if (!active() || !level.isClientSide || player !== mc.player) return@register InteractionResult.PASS
            place(hit)
            InteractionResult.FAIL
        }

        AttackBlockCallback.EVENT.register { player, level, _, pos, _ ->
            if (!active() || !level.isClientSide || player !== mc.player) return@register InteractionResult.PASS
            if (pos in placed) removePlaced(mc.level ?: return@register InteractionResult.FAIL, pos)
            InteractionResult.FAIL
        }

        AttackEntityCallback.EVENT.register { player, level, _, entity, _ ->
            if (!active() || !level.isClientSide || player !== mc.player) return@register InteractionResult.PASS
            if (entity is FallingBlockEntity && falling.remove(entity) != null) entity.discard()
            InteractionResult.FAIL
        }

        on<TickEvent.End> {
            for ((pos, state) in placed.entries.toList()) {
                if (!state.canSurvive(level, pos)) {
                    removePlaced(level, pos)
                    continue
                }
                if (level.getBlockState(pos) != state) level.setBlock(pos, state, 3)
                if (state.block is FallingBlock && FallingBlock.isFree(level.getBlockState(pos.below()))) startFalling(level, pos, state)
            }
            val it = falling.entries.iterator()
            while (it.hasNext()) {
                val (entity, state) = it.next()
                if (!entity.isAlive) {
                    it.remove()
                    continue
                }
                if (!entity.onGround()) continue
                val pos = entity.blockPosition().immutable()
                if (level.getBlockState(pos).canBeReplaced() && state.canSurvive(level, pos)) {
                    level.setBlock(pos, state, 3)
                    placed[pos] = state
                }
                entity.discard()
                it.remove()
            }
        }

        on<WorldChangeEvent> {
            placed.clear()
            falling.keys.forEach { it.discard() }
            falling.clear()
        }
    }

    private fun active() = enabled && editMode

    private fun select(raw: String) {
        val input = raw.trim().lowercase()
        val block = Identifier.tryParse(input)?.let { BuiltInRegistries.BLOCK.getOptional(it).orElse(null) }
        if (block == null || block.defaultBlockState().isAir) return ashyMessage("No block called $input.")
        selected = block
        if (!enabled) toggle()
        ashyMessage("Configing Blocks: selected ${BuiltInRegistries.BLOCK.getKey(block)}.")
    }

    private fun place(hit: BlockHitResult) {
        val block = selected ?: return
        val level = mc.level ?: return
        val player = mc.player ?: return
        val pos = hit.blockPos.relative(hit.direction).immutable()
        if (pos in placed || !level.getBlockState(pos).canBeReplaced()) return
        var state = block.defaultBlockState()
        val item = block.asItem()
        if (item is BlockItem) state = block.getStateForPlacement(BlockPlaceContext(player, InteractionHand.MAIN_HAND, ItemStack(item), hit)) ?: return
        if (!state.canSurvive(level, pos) || !level.isUnobstructed(state, pos, CollisionContext.placementContext(player))) return
        placed[pos] = state
        level.setBlock(pos, state, 3)
        if (state.block is FallingBlock && FallingBlock.isFree(level.getBlockState(pos.below()))) startFalling(level, pos, state)
        while (placed.size > CAP) removePlaced(level, placed.keys.first())
    }

    private fun removePlaced(level: ClientLevel, pos: BlockPos) {
        if (placed.remove(pos) != null && !level.getBlockState(pos).isAir) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)
    }

    private fun startFalling(level: ClientLevel, pos: BlockPos, state: BlockState) {
        if (placed.remove(pos) == null) return
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)
        val entity = FallingBlockEntity(EntityType.FALLING_BLOCK, level)
        entity.blockState = state
        entity.setPos(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)
        entity.setStartPos(pos)
        entity.dropItem = false
        level.addFreshEntity(entity)
        falling[entity] = state
    }

    override fun onDisable() {
        super.onDisable()
        editMode = false
        mc.level?.let { level -> placed.keys.toList().forEach { removePlaced(level, it) } }
        falling.keys.forEach { it.discard() }
        falling.clear()
    }
}
