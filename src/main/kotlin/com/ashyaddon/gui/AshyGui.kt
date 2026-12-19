package com.ashyaddon.gui

import com.ashyaddon.AshyAddon
import com.ashyaddon.Categories
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.clickgui.HudManager
import com.odtheking.odin.clickgui.settings.RenderableSetting
import com.odtheking.odin.clickgui.settings.Setting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.render.Corners
import net.minecraft.client.input.KeyEvent

/** Everything in this menu is ours, so it leaves the prefix off. */
val Module.label: String get() = name.removePrefix(AshyAddon.PREFIX)

val Module.keybind: KeybindSetting? get() = settings["Keybind"] as? KeybindSetting

/** Ashfall's menu: categories on the left, feature cards beside them, and a drawer for the settings. */
class AshyGui {

    val motions = Motions()
    val text = TextEdit()
    val selector = Selector(this)
    val colours = ColorPopup(this)
    val sounds = SoundPicker(this)
    val drawer = SettingsDrawer(this)
    private val rail = CategoryRail(this)
    private val grid = ModuleGrid(this)
    private val search = SearchField(this)
    private val tooltip = Tooltip(this)
    private val particles = Particles()

    var layout = GuiLayout(1920f, 1080f, 100f)
        private set
    /** The theme being drawn, which is the old one while a new one wipes over it. */
    var theme = AshTheme.ASH
        private set
    var page = START
        private set
    /** The keybind waiting for a key. */
    var binding: KeybindSetting? = null

    private var pending: Page? = null
    private var shownQuery = ""
    private val matches = HashMap<Module, Setting<*>>()
    private var outgoing: AshTheme? = null
    private var wipe = 0f
    private var lift = 0f
    // the key that opened the menu or was just bound can still arrive as a typed letter
    private var skipChar = false

    fun opened() {
        motions.clear()
        skipChar = true
        if (!Menu.rememberPlace) {
            page = START
            drawer.reset()
            search.clear()
        }
        showPage(true)
    }

    fun closed() {
        closePopups()
        search.blur()
        tooltip.clear()
        binding = null
        pending = null
        outgoing = null
    }

    private fun closePopups() {
        selector.close()
        colours.close()
        sounds.close()
        text.blur()
    }

    private fun modulesIn(page: Page) = if (page.settings) listOf(Menu) else AshyAddon.features.filter { it.category === page.shown }.sortedBy { it.label }

    private fun showPage(animate: Boolean) {
        shownQuery = search.query
        matches.clear()
        if (search.active) grid.show(found(shownQuery), false, "Nothing matches \"$shownQuery\".", animate)
        else grid.show(modulesIn(page), page.settings, "Nothing in this section yet.", animate)
    }

    private fun found(query: String): List<Module> {
        val wanted = query.trim()
        return (AshyAddon.features + Menu).mapNotNull { module ->
            val setting = module.settings.values.firstOrNull { it.name.contains(wanted, true) && (it as? RenderableSetting)?.isVisible != false }
            val rank = when {
                module.label.equals(wanted, true) -> 0
                module.label.startsWith(wanted, true) -> 1
                module.label.contains(wanted, true) -> 2
                module.category.name.contains(wanted, true) -> 3
                setting != null -> 4.also { matches[module] = setting }
                else -> return@mapNotNull null
            }
            module to rank
        }.sortedWith(compareBy({ it.second }, { it.first.label })).map { it.first }
    }

    private fun requestPage(target: Page) {
        if (target == page && !search.active) return
        pending = target
        drawer.close()
        closePopups()
    }

    private fun advancePage(): Float {
        val query = search.query
        if (query != shownQuery) {
            val switching = query.isEmpty() || shownQuery.isEmpty()
            if (switching) {
                drawer.close()
                closePopups()
            }
            showPage(switching)
        }
        val next = pending ?: return 1f
        val swap = motions.of("page:swap", 1f)
        val alpha = motions.slide("page:swap", 0f, 170f, Ease.SOFT, 1f)
        if (alpha > 0.03f) return alpha
        page = next
        pending = null
        search.clear()
        showPage(true)
        swap.snap(1f)
        // the new page's cards fade themselves in from nothing
        return 0f
    }

    fun render(width: Float, height: Float, mouseX: Float, screenY: Float) {
        val delta = motions.beginFrame(Menu.reducedMotion)
        layout = GuiLayout(width, height, Menu.scale)
        val open = motions.slide("gui:open", 1f, 520f)
        lift = (1f - open) * layout.px(14f)
        val mouseY = screenY - lift

        val pageAlpha = advancePage()
        val available = (layout.contentWidth - drawer.slide * layout.drawerW).coerceAtLeast(layout.px(160f))
        rail.layout()
        grid.layout(available)
        search.layout(available)
        particles.advance(delta, Menu.theme.particles, Menu.reducedMotion)
        if (outgoing != null) {
            wipe += delta / if (Menu.reducedMotion) WIPE_SECONDS * 0.2f else WIPE_SECONDS
            if (wipe >= 1f) outgoing = null
        }
        describeHovered(mouseX, mouseY)

        theme = Menu.theme
        Draw.rect(0f, 0f, width, height, theme.scrim)
        Draw.faded(open) {
            Draw.moved(0f, lift) {
                val old = outgoing
                if (old == null) renderMenu(pageAlpha, mouseX, mouseY)
                else {
                    theme = old
                    renderMenu(pageAlpha, mouseX, mouseY)
                    theme = Menu.theme
                    renderWipe(Ease.WIPE.at(wipe) * width) { renderMenu(pageAlpha, mouseX, mouseY) }
                }
            }
        }
    }

    private inline fun renderWipe(edge: Float, menu: () -> Unit) {
        Draw.layer()
        Draw.clip(0f, 0f, edge, layout.height, menu)
        Draw.layer()
        val feather = layout.px(46f)
        val glow = theme.accent(0.16f)
        val clear = theme.accent(0f)
        Draw.gradient(edge - feather, layout.panelY, feather, layout.panelH, clear, glow, glow, clear)
        Draw.rect(edge - layout.line, layout.panelY, layout.line, layout.panelH, theme.accent(0.28f))
    }

    private fun renderMenu(pageAlpha: Float, mouseX: Float, mouseY: Float) {
        val layout = layout
        particles.render(theme.particles, 0f, 0f, layout.width, layout.height, layout.unit, 1f)
        Draw.layer()
        Draw.shadow(layout.panelX, layout.panelY, layout.panelW, layout.panelH, layout.px(28f), layout.panelRadius)
        Draw.round(layout.panelX, layout.panelY, layout.panelW, layout.panelH, layout.panelRadius, theme.panel)
        renderWorkGround()
        Draw.clip(layout.panelX, layout.panelY, layout.panelW, layout.panelH) {
            particles.render(theme.particles, layout.panelX, layout.panelY, layout.panelW, layout.panelH, layout.unit, 0.45f)
        }
        Draw.layer()
        // the mouse only reaches the part that's on top
        val covered = selector.isOpen || colours.isOpen || sounds.isOpen
        val underX = if (covered || drawer.contains(mouseX, mouseY)) -1f else mouseX
        rail.render(underX, mouseY)
        grid.render(kicker(), title(), pageAlpha, underX, mouseY)
        search.render(underX, mouseY)
        drawer.render(if (covered) -1f else mouseX, mouseY)
        Draw.layer()
        Draw.border(layout.panelX, layout.panelY, layout.panelW, layout.panelH, layout.panelRadius, layout.line, theme.panelBorder)
        selector.render(mouseX, mouseY)
        colours.render()
        sounds.render(mouseX, mouseY)
        Draw.layer()
        tooltip.render()
    }

    // lit from the top left, fading out 60% of the way to the right at the bottom
    private fun renderWorkGround() {
        val dx = layout.workW * 0.6f
        val dy = layout.panelH
        fun shade(x: Float, y: Float) = AshTheme.blend(theme.workTop, theme.workBottom, ((x * dx + y * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f))
        Draw.gradient(
            layout.workX, layout.panelY, layout.workW, layout.panelH, shade(0f, 0f), shade(layout.workW, 0f), shade(layout.workW, dy), shade(0f, dy),
            Corners(0f, layout.panelRadius, layout.panelRadius, 0f)
        )
    }

    private fun kicker() = when {
        search.active -> "Search"
        page.settings -> "AshyAddon"
        page.category.sectioned -> page.category.label
        else -> "Category"
    }

    private fun title() = when {
        search.active -> if (grid.size == 0) "No results" else if (grid.size == 1) "1 result" else "${grid.size} results"
        page.settings -> "Settings"
        page.category.sectioned -> GuiCategory.sectionLabel(page.section)
        else -> page.category.label
    }

    private fun describeHovered(mouseX: Float, mouseY: Float) {
        val covered = selector.isOpen || colours.isOpen || sounds.isOpen
        val setting = drawer.settingAt(mouseX, mouseY)
        val module = grid.moduleAt(mouseX, mouseY)
        val copy = when {
            covered -> null
            binding != null && (setting === binding || module?.keybind === binding) -> "Press a key or click to bind it. Escape or Backspace unbinds it, right click leaves it alone."
            drawer.contains(mouseX, mouseY) -> setting?.description?.takeIf { Menu.settingTips }
            !Menu.moduleTips -> null
            module != null -> module.description
            grid.hudEditorAt(mouseX, mouseY) -> "Arrange every HUD widget by dragging it, Odin's included."
            else -> null
        }
        tooltip.advance(copy, mouseX, mouseY)
    }

    private fun bind(key: InputConstants.Key) {
        binding?.value = key
        binding = null
    }

    fun mouseClicked(mouseX: Float, screenY: Float, button: Int, doubled: Boolean) {
        val mouseY = screenY - lift
        when {
            binding != null -> if (button == InputConstants.MOUSE_BUTTON_RIGHT) binding = null else bind(InputConstants.Type.MOUSE.getOrCreate(button))
            selector.isOpen -> selector.click()
            sounds.isOpen -> if (sounds.contains(mouseX, mouseY)) sounds.click(mouseX, mouseY) else sounds.close()
            text.press(mouseX, mouseY, doubled) -> Unit
            colours.isOpen -> if (!colours.click(mouseX, mouseY)) colours.close()
            drawer.contains(mouseX, mouseY) -> {
                search.blur()
                drawer.click(mouseX, mouseY, button)
            }
            else -> {
                text.blur()
                if (!search.click(mouseX, mouseY)) {
                    search.blur()
                    clickPage(mouseX, mouseY, button)
                }
            }
        }
    }

    private fun clickPage(mouseX: Float, mouseY: Float, button: Int) {
        val module = grid.moduleAt(mouseX, mouseY)
        if (module != null) {
            when (button) {
                InputConstants.MOUSE_BUTTON_LEFT -> if (module === Menu) openSettings(module) else module.toggle()
                InputConstants.MOUSE_BUTTON_RIGHT -> openSettings(module)
                InputConstants.MOUSE_BUTTON_MIDDLE -> binding = module.keybind
            }
            return
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return
        if (grid.hudEditorAt(mouseX, mouseY)) return mc.gui.setScreen(HudManager)
        grid.themeAt(mouseX, mouseY)?.let { return pickTheme(it) }
        rail.pageAt(mouseX, mouseY)?.let { return requestPage(it) }
        if (!Paint.inside(mouseX, mouseY, layout.panelX, layout.panelY, layout.panelW, layout.panelH)) drawer.close()
    }

    private fun openSettings(module: Module) {
        drawer.toggle(module)
        matches[module]?.let { drawer.scrollTo(it) }
    }

    private fun pickTheme(picked: AshTheme) {
        if (picked == Menu.theme || outgoing != null) return
        outgoing = Menu.theme
        wipe = 0f
        Menu.theme = picked
    }

    fun mouseReleased() {
        text.release()
        colours.released()
        drawer.rows.released()
    }

    fun mouseDragged(mouseX: Float, screenY: Float): Boolean = text.drag(mouseX) || colours.dragged(mouseX, screenY - lift) || drawer.rows.dragged(mouseX)

    fun mouseScrolled(mouseX: Float, screenY: Float, amount: Float) {
        val mouseY = screenY - lift
        when {
            selector.isOpen -> selector.scrolled(amount)
            sounds.isOpen -> sounds.scrolled(amount)
            colours.isOpen -> Unit
            drawer.contains(mouseX, mouseY) -> drawer.scrolled(amount)
            mouseX < layout.workX -> rail.scrolled(amount)
            else -> grid.scrolled(amount)
        }
    }

    /** False leaves the key to the screen, which closes on Escape or the menu's own key. */
    fun keyPressed(event: KeyEvent): Boolean {
        skipChar = false
        val key = event.key
        when {
            binding != null -> {
                bind(if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_BACKSPACE) InputConstants.UNKNOWN else InputConstants.getKey(event))
                skipChar = true
            }
            selector.isOpen -> selector.keyPressed(key)
            sounds.isOpen -> sounds.keyPressed(event)
            text.focused -> text.keyPressed(event)
            search.focused && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) -> {
                search.blur()
                grid.first?.let(::openSettings)
            }
            search.keyPressed(event) -> Unit
            // the menu's own key may be a letter, which shouldn't close it halfway through a search
            key != InputConstants.KEY_ESCAPE -> return search.focused
            colours.isOpen -> colours.close()
            search.active -> search.clear()
            else -> return false
        }
        return true
    }

    fun charTyped(typed: String) {
        when {
            skipChar -> skipChar = false
            selector.isOpen || binding != null -> Unit
            sounds.isOpen -> sounds.type(typed)
            text.focused -> text.insert(typed)
            !colours.isOpen -> search.type(typed)
        }
    }

    private companion object {
        val START = Page(GuiCategory.RENDER, Categories.ASHY_DUNGEON)
        const val WIPE_SECONDS = 2f
    }
}
