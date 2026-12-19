package com.ashyaddon.utils

import com.ashyaddon.events.WorldChangeEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket
import net.minecraft.world.level.block.AbstractSkullBlock
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.LeverBlock
import net.minecraft.world.level.block.state.BlockState
import java.util.concurrent.ConcurrentHashMap

/** Which clicked secrets the server has answered, from the block changes it sends back. */
object SecretSignals {
    private class Attempt(val at: Long, val before: BlockState)

    private const val ATTEMPT_WINDOW_MS = 3000L
    private const val LEVER_RECLICK_MS = 2000L
    private const val CHEST_LID = 1

    private val pending = ConcurrentHashMap<BlockPos, Attempt>()
    private val answered = ConcurrentHashMap<BlockPos, Long>()
    private val flippedTo = ConcurrentHashMap<BlockPos, Boolean>()
    // until when a secret is left alone; MAX_VALUE is for good
    private val spent = ConcurrentHashMap<BlockPos, Long>()

    init {
        onReceive<ClientboundBlockUpdatePacket> { blockUpdated(pos, blockState) }
        onReceive<ClientboundSectionBlocksUpdatePacket> { runUpdates { pos, state -> blockUpdated(pos, state) } }
        onReceive<ClientboundBlockEventPacket> { if (block is ChestBlock && b0 == CHEST_LID && b1 > 0) confirm(pos) }
        on<WorldChangeEvent> {
            pending.clear()
            answered.clear()
            flippedTo.clear()
            spent.clear()
        }
    }

    fun attempted(pos: BlockPos, before: BlockState) {
        pending[pos.immutable()] = Attempt(System.currentTimeMillis(), before)
    }

    private fun blockUpdated(pos: BlockPos, after: BlockState) {
        val before = pending[pos]?.before ?: return
        if (before.block is LeverBlock && after.block is LeverBlock) {
            if (before.getValue(LeverBlock.POWERED) == after.getValue(LeverBlock.POWERED)) return
            flippedTo[pos.immutable()] = after.getValue(LeverBlock.POWERED)
        } else if (before.block is ChestBlock || before == after) return
        confirm(pos)
    }

    private fun confirm(pos: BlockPos) {
        val attempt = pending.remove(pos) ?: return
        val now = System.currentTimeMillis()
        if (now - attempt.at > ATTEMPT_WINDOW_MS) return
        answered[pos.immutable()] = now
        val block = attempt.before.block
        if (block is LeverBlock) spent.merge(pos.immutable(), now + LEVER_RECLICK_MS, ::maxOf)
        else if (block !is AbstractSkullBlock) spend(pos)
    }

    fun spend(pos: BlockPos) {
        pending.remove(pos)
        spent[pos.immutable()] = Long.MAX_VALUE
    }

    fun isSpent(pos: BlockPos) = System.currentTimeMillis() < (spent[pos] ?: 0L)

    fun writtenOff(pos: BlockPos) = spent[pos] == Long.MAX_VALUE

    /** Whether a lever still stands the way our click put it. */
    fun flipStands(pos: BlockPos, now: BlockState) = now.block is LeverBlock && flippedTo[pos] == now.getValue(LeverBlock.POWERED)

    fun answeredAt(pos: BlockPos) = answered[pos] ?: 0L
}
