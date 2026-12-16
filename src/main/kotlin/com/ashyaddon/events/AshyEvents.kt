package com.ashyaddon.events

import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.core.CancellableEvent
import com.odtheking.odin.events.core.Event
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import com.ashyaddon.utils.MoveFix
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.ClientInput

object TickStartEvent : Event

// Odin's LevelEvent.Load only fires on join; Hypixel server switches swap the level without reconnecting.
class WorldChangeEvent(val level: ClientLevel?) : Event

/** After the keyboard input ticks, before the player moves; handlers may replace [input]'s keys. */
class MoveInputEvent(val input: ClientInput) : Event

interface MotionEvent : Event {
    class Pre : CancellableEvent(), MotionEvent
    object Post : MotionEvent
}

/** After a container screen has drawn, for overlays that sit on top of it. */
class ContainerOverlayEvent(val screen: AbstractContainerScreen<*>, val graphics: GuiGraphicsExtractor) : Event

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
    }

    @JvmStatic
    fun input(input: ClientInput) {
        MoveInputEvent(input).postAndCatch()
        MoveFix.apply(input)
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
