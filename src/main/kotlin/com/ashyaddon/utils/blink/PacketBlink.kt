package com.ashyaddon.utils.blink

import com.ashyaddon.events.WorldChangeEvent
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.core.on
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import net.minecraft.network.protocol.common.ServerboundPongPacket
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import java.util.concurrent.CopyOnWriteArrayList

/** Blink 2: queues whole ticks of packets and lets them out one at a time while you move, or all at once on the key. */
object PacketBlink {
    private const val PING_DRAIN = 3

    private val segments = CopyOnWriteArrayList<Packet<*>>()
    private val aside = CopyOnWriteArrayList<Packet<*>>()
    private val passing = ThreadLocal<Packet<*>?>()
    @Volatile private var holding = false
    @Volatile private var lastMove: ServerboundMovePlayerPacket? = null
    @Volatile private var moved = false

    var chargeLimit = 10

    init {
        on<WorldChangeEvent> { forget() }
    }

    fun holding() = holding

    fun hold() {
        holding = true
    }

    fun charge() = segments.count { it is ServerboundClientTickEndPacket }

    fun blink(): Int = charge().also { release() }

    @JvmStatic
    fun onSend(packet: Packet<*>): Boolean {
        if (!holding || mc.level == null || passing.get() === packet || packet is ServerboundContainerClickPacket) return false
        when (packet) {
            is ServerboundMovePlayerPacket -> {
                moved = true
                lastMove = packet
            }
            is ServerboundPongPacket, is ServerboundKeepAlivePacket -> segments.add(packet)
            is ServerboundClientTickEndPacket -> {
                segments.add(packet)
                if (moved || charge() > chargeLimit) releaseFirst()
            }
            else -> aside.add(packet)
        }
        return true
    }

    private fun forget() {
        holding = false
        segments.clear()
        aside.clear()
        lastMove = null
        moved = false
    }

    private fun releaseFirst() {
        moved = false
        drainPings()
        while (segments.isNotEmpty()) {
            val packet = segments.removeAt(0)
            if (packet is ServerboundClientTickEndPacket) {
                sendAside()
                lastMove?.let { send(it) }
                lastMove = null
            }
            send(packet)
            if (packet is ServerboundClientTickEndPacket) return
        }
    }

    private fun drainPings() {
        val pings = segments.filter { it !is ServerboundClientTickEndPacket }
        if (pings.size <= chargeLimit || charge() <= chargeLimit - 2) return
        for (ping in pings.take(PING_DRAIN)) {
            send(ping)
            segments.remove(ping)
        }
    }

    /** Sends everything, running the player one tick for each tick that was held. */
    @JvmStatic
    fun release() {
        if (!mc.isSameThread) return mc.execute { release() }
        holding = false
        while (segments.isNotEmpty()) {
            val packet = segments.removeAt(0)
            if (packet is ServerboundClientTickEndPacket) {
                sendAside()
                mc.player?.let {
                    it.tick()
                    it.sendChanges()
                }
            }
            send(packet)
        }
        sendAside()
        lastMove = null
        moved = false
    }

    private fun sendAside() {
        while (aside.isNotEmpty()) send(aside.removeAt(0))
    }

    private fun send(packet: Packet<*>) {
        val outer = passing.get()
        passing.set(packet)
        try {
            mc.connection?.send(packet)
        } finally {
            passing.set(outer)
        }
    }
}
