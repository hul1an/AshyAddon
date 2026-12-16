package com.ashyaddon.utils

import com.odtheking.odin.OdinMod.mc
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * Client-side see-through blocks: the block is swapped for a barrier (invisible, still clickable) and the
 * original collision is kept, so movement matches what the server expects.
 */
object GhostBlocks {
    private class Ghost(val state: BlockState, val blockEntity: CompoundTag?, val collision: VoxelShape)

    private const val CAP = 4096
    private val ghosts = LinkedHashMap<BlockPos, Ghost>()
    @Volatile
    private var any = false

    init {
        ClientChunkEvents.CHUNK_LOAD.register { _, chunk -> chunkReplaced(chunk.pos) }
        ClientChunkEvents.CHUNK_UNLOAD.register { _, chunk -> chunkReplaced(chunk.pos) }
    }

    fun any() = any

    fun isGhost(pos: BlockPos) = any && ghosts.containsKey(pos)

    @JvmStatic
    fun collisionOf(pos: BlockPos): VoxelShape? = if (any) ghosts[pos]?.collision else null

    fun refusal(level: ClientLevel, pos: BlockPos): String? {
        if (ghosts.containsKey(pos)) return "already ghosted"
        val state = level.getBlockState(pos)
        return when {
            state.isAir -> "air"
            state.renderShape != RenderShape.MODEL -> "already invisible"
            state.getCollisionShape(level, pos).isEmpty -> "nothing solid to see through"
            else -> null
        }
    }

    fun hide(level: ClientLevel, pos: BlockPos): Boolean {
        if (refusal(level, pos) != null) return false
        val key = pos.immutable()
        val state = level.getBlockState(key)
        val data = if (state.hasBlockEntity()) level.getBlockEntity(key)?.saveWithFullMetadata(level.registryAccess()) else null
        ghosts[key] = Ghost(state, data, state.getCollisionShape(level, key))
        any = true
        level.setBlock(key, Blocks.BARRIER.defaultBlockState(), 3)
        trim(level)
        return true
    }

    fun restore(level: ClientLevel, pos: BlockPos): Boolean {
        val ghost = ghosts.remove(pos)
        if (ghosts.isEmpty()) any = false
        ghost ?: return false
        put(level, pos, ghost)
        return true
    }

    /** The server changed the block, so ours is gone. */
    fun confirmed(pos: BlockPos) {
        if (any && ghosts.remove(pos) != null && ghosts.isEmpty()) any = false
    }

    private fun chunkReplaced(chunk: ChunkPos) {
        if (!any) return
        ghosts.keys.removeIf { ChunkPos.containing(it) == chunk }
        if (ghosts.isEmpty()) any = false
    }

    fun restoreAll() {
        if (!any) return
        val all = ghosts.entries.map { it.key to it.value }
        ghosts.clear()
        any = false
        val level = mc.level ?: return
        for ((pos, ghost) in all) put(level, pos, ghost)
    }

    fun forget() {
        ghosts.clear()
        any = false
    }

    private fun put(level: ClientLevel, pos: BlockPos, ghost: Ghost) {
        if (!level.getBlockState(pos).`is`(Blocks.BARRIER)) return
        level.setBlock(pos, ghost.state, 3)
        val data = ghost.blockEntity ?: return
        BlockEntity.loadStatic(pos, ghost.state, data, level.registryAccess())?.let { level.setBlockEntity(it) }
    }

    private fun trim(level: ClientLevel) {
        while (ghosts.size > CAP) {
            val oldest = ghosts.keys.first()
            put(level, oldest, ghosts.remove(oldest)!!)
        }
        if (ghosts.isEmpty()) any = false
    }
}
