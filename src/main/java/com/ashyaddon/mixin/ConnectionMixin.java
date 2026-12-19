package com.ashyaddon.mixin;

import com.ashyaddon.utils.blink.PacketBlink;
import com.ashyaddon.utils.blink.TickBlink;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public abstract class ConnectionMixin {

    @Shadow
    public abstract PacketFlow getSending();

    // past the head, so Odin's send event has already had its say
    @Inject(method = "sendPacket", at = @At(value = "FIELD", target = "Lnet/minecraft/network/Connection;sentPackets:I", ordinal = 0), cancellable = true)
    private void ashy$blink(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (getSending() != PacketFlow.SERVERBOUND) return;
        if (PacketBlink.onSend(packet) || TickBlink.onSend((Connection) (Object) this, packet, listener, flush)) ci.cancel();
    }
}
