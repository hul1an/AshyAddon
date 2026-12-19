package com.ashyaddon.gui

import com.ashyaddon.AshyAddon
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

object AshyScreen : Screen(Component.literal("AshyAddon")) {

    private val gui = AshyGui()

    private val scale get() = mc.window.guiScale

    override fun isPauseScreen() = false

    override fun shouldCloseOnEsc() = false

    override fun added() {
        super.added()
        // the game sends no typed letters until a screen asks for them
        mc.textInputManager().startTextInput(this)
        gui.opened()
    }

    override fun removed() {
        super.removed()
        mc.textInputManager().stopTextInput(this)
        gui.closed()
        AshyAddon.config.save()
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        if (Menu.backgroundBlur) graphics.blurBeforeThisStratum()
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val window = mc.window
        val x = mc.mouseHandler.getScaledXPos(window) * scale
        val y = mc.mouseHandler.getScaledYPos(window) * scale
        Draw.frame(graphics) { gui.render(window.width.toFloat(), window.height.toFloat(), x.toFloat(), y.toFloat()) }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        gui.mouseClicked((event.x * scale).toFloat(), (event.y * scale).toFloat(), event.button(), doubleClick)
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        gui.mouseReleased()
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean = gui.mouseDragged((event.x * scale).toFloat(), (event.y * scale).toFloat())

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        gui.mouseScrolled((mouseX * scale).toFloat(), (mouseY * scale).toFloat(), verticalAmount.toFloat())
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (!gui.keyPressed(event) && (event.isEscape || Menu.opensWith(event))) onClose()
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        gui.charTyped(event.codepointAsString())
        return true
    }
}
