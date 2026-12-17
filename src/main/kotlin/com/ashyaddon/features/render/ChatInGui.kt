package com.ashyaddon.features.render

import com.ashyaddon.events.ContainerOverlayEvent
import com.odtheking.odin.events.ScreenEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent

/**
 * A ChatScreen kept alongside the open container instead of replacing it: keys and clicks go to the chat
 * while it's open, and it draws over the container.
 */
object ChatInGui : Module(
    name = "(A) Chat In GUI",
    category = Category.SKYBLOCK,
    description = "Lets you type in chat while a container is open."
) {
    private var chat: ChatScreen? = null
    private var host: Screen? = null
    private var routing = false
    // the key that opened chat also types its character; drop that one
    private var swallowChar = false

    init {
        on<ContainerOverlayEvent> {
            val open = active() ?: return@on
            if (screen !== host) return@on
            if (open.width != screen.width || open.height != screen.height) open.resize(screen.width, screen.height)
            graphics.nextStratum()
            open.extractRenderState(graphics, 0, 0, 0f)
        }

        on<ScreenEvent.MouseClick> {
            val open = active() ?: return@on
            if (screen === host && route { open.mouseClicked(click, false) }) cancel()
        }
    }

    private fun active(): ChatScreen? = if (chat != null && mc.gui.screen() === host) chat else null

    private fun open(screen: AbstractContainerScreen<*>, event: KeyEvent): Boolean {
        if (!enabled || mc.player == null || active() != null) return false
        val initial = when {
            mc.options.keyChat.matches(event) -> ""
            mc.options.keyCommand.matches(event) -> "/"
            else -> return false
        }
        chat = ChatScreen(initial, false).also { it.init(screen.width, screen.height) }
        host = screen
        swallowChar = true
        return true
    }

    private fun close() {
        val closing = chat
        chat = null
        host = null
        closing?.removed()
    }

    private fun route(call: () -> Boolean): Boolean {
        routing = true
        try {
            return call()
        } finally {
            routing = false
        }
    }

    /** True when the screen change should be dropped: the chat closing itself must not close the container. */
    @JvmStatic
    fun screenChanging(next: Screen?): Boolean {
        if (chat == null) return false
        if (routing && next == null) {
            close()
            return true
        }
        if (next !== host) close()
        return false
    }

    /** True when the key was used here. Action 0 is release. */
    @JvmStatic
    fun keyPress(action: Int, event: KeyEvent): Boolean {
        val open = active()
        if (open == null) {
            val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return false
            return action != 0 && open(screen, event)
        }
        if (action == 0) route { open.keyReleased(event) } else route { open.keyPressed(event) }
        return true
    }

    @JvmStatic
    fun charTyped(event: CharacterEvent): Boolean {
        val open = active() ?: return false
        if (swallowChar) {
            swallowChar = false
            return true
        }
        route { open.charTyped(event) }
        return true
    }

    override fun onDisable() {
        super.onDisable()
        close()
    }
}
