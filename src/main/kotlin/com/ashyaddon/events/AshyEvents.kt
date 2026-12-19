package com.ashyaddon.events

import com.ashyaddon.utils.MoveFix
import com.ashyaddon.utils.blink.TickBlink
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.core.CancellableEvent
import com.odtheking.odin.events.core.Event
import com.odtheking.odin.utils.noControlCodes
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.ClientInput
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier

object TickStartEvent : Event

// Odin's LevelEvent.Load only fires on join; Hypixel server switches swap the level without reconnecting.
class WorldChangeEvent(val level: ClientLevel?) : Event

/** After the keyboard input ticks, before the player moves; handlers may replace [input]'s keys. */
class MoveInputEvent(val input: ClientInput) : Event

interface MotionEvent : Event {
    class Pre : CancellableEvent(), MotionEvent
    object Post : MotionEvent
}

/** Before a frame is drawn. */
class FrameEvent(val partialTick: Float) : Event

/** After a container screen has drawn, for overlays that sit on top of it. */
class ContainerOverlayEvent(val screen: AbstractContainerScreen<*>, val graphics: GuiGraphicsExtractor) : Event

/** Over the game and under the HUD, every frame the HUD is drawn. */
class OverlayRenderEvent(val graphics: GuiGraphicsExtractor, val partialTick: Float) : Event

/** Any line added to the chat box, including the ones other mods add on this side only. */
class ChatShownEvent(val message: String) : Event

object AshyEvents {
    private var lastLevel: ClientLevel? = null

    fun install() {
        ClientTickEvents.START_CLIENT_TICK.register {
            if (mc.level !== lastLevel) {
                lastLevel = mc.level
                WorldChangeEvent(lastLevel).postAndCatch()
            }
            TickStartEvent.postAndCatch()
        }
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("ashyaddon", "overlay")) { graphics, delta ->
            if (mc.level != null && !mc.gui.hud.isHidden) OverlayRenderEvent(graphics, delta.getGameTimeDeltaPartialTick(true)).postAndCatch()
        }
    }

    @JvmStatic
    fun input(input: ClientInput) {
        // a dash replays keys that already went through here
        if (input is TickBlink.DashInput) return
        MoveInputEvent(input).postAndCatch()
        MoveFix.apply(input)
    }

    @JvmStatic
    fun chatShown(message: Component) {
        ChatShownEvent(message.string.noControlCodes).postAndCatch()
    }

    @JvmStatic
    fun frame() {
        FrameEvent(mc.deltaTracker.getGameTimeDeltaPartialTick(true)).postAndCatch()
    }

    @JvmStatic
    fun preMotion(): Boolean = MotionEvent.Pre().postAndCatch()

    @JvmStatic
    fun postMotion() {
        MotionEvent.Post.postAndCatch()
    }

    @JvmStatic
    fun containerOverlay(screen: AbstractContainerScreen<*>, graphics: GuiGraphicsExtractor) {
        ContainerOverlayEvent(screen, graphics).postAndCatch()
    }
}
