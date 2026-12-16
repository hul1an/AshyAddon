package com.ashyaddon.utils

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on

/** Feeds [SlayerBoss] the chat, packets and ticks it reads. */
object SlayerTracker {
    init {
        on<MessageEvent.Chat> { SlayerBoss.onChat(message) }
        on<TickStartEvent> { SlayerBoss.onTick() }
        on<PacketEvent.Send> { SlayerBoss.onSent(packet) }
        on<PacketEvent.Receive> { SlayerBoss.onReceived(packet) }
        on<WorldChangeEvent> { SlayerBoss.onWorldChange() }
    }
}
