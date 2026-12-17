package com.ashyaddon.mixin;

import java.util.List;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ChatComponent.class)
public interface ChatComponentAccessor {
    @Accessor("allMessages")
    List<GuiMessage> ashy$allMessages();

    @Accessor("chatScrollbarPos")
    int ashy$scroll();

    @Accessor("chatScrollbarPos")
    void ashy$setScroll(int pos);
}
