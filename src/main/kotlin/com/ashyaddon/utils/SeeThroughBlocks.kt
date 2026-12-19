package com.ashyaddon.utils

import com.odtheking.odin.OdinMod.mc
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import it.unimi.dsi.fastutil.longs.LongSet
import it.unimi.dsi.fastutil.longs.LongSets
import net.minecraft.core.BlockPos

/** Blocks the chunk builder is told are air, so what's behind them is drawn. The world itself keeps them. */
object SeeThroughBlocks {
    // the chunk build threads read this, so it's swapped whole and never changed in place
    @Volatile private var hidden: LongSet = LongSets.EMPTY_SET

    @JvmStatic
    fun hides(x: Int, y: Int, z: Int): Boolean {
        val set = hidden
        return !set.isEmpty() && set.contains(BlockPos.asLong(x, y, z))
    }

    fun set(next: LongSet) {
        val previous = hidden
        if (previous == next) return
        hidden = LongOpenHashSet(next)
        previous.forEach { if (!next.contains(it)) rebuild(it) }
        next.forEach { if (!previous.contains(it)) rebuild(it) }
    }

    fun clear() = set(LongSets.EMPTY_SET)

    private fun rebuild(at: Long) {
        val x = BlockPos.getX(at)
        val y = BlockPos.getY(at)
        val z = BlockPos.getZ(at)
        // one block out, since the neighbours' faces show now
        mc.level?.setSectionRangeDirty((x - 1) shr 4, (y - 1) shr 4, (z - 1) shr 4, (x + 1) shr 4, (y + 1) shr 4, (z + 1) shr 4)
    }
}
