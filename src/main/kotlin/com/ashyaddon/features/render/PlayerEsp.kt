package com.ashyaddon.features.render

import com.ashyaddon.events.OverlayRenderEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.features.misc.AntiBot
import com.ashyaddon.features.partygames.MurderMystery
import com.ashyaddon.utils.Places
import com.ashyaddon.utils.ScoreboardUtils
import com.ashyaddon.utils.ScreenProjection
import com.mojang.blaze3d.vertex.PoseStack
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.Color.Companion.multiplyAlpha
import com.odtheking.odin.utils.render.*
import com.odtheking.odin.utils.renderBoundingBox
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.PlayerFaceExtractor
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.util.ARGB
import net.minecraft.util.FormattedCharSequence
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object PlayerEsp : Module(
    name = "(A) Player ESP",
    category = Category.RENDER,
    description = "Boxes, outlines, chams, nametags, health bars and gear for other players."
) {
    private enum class Shape(private val label: String) { FULL("Outline"), FILLED("Filled"), BOTH("Filled Outline"); override fun toString() = label }
    private enum class BoxColour(private val label: String) { RANK("Rank"), CUSTOM("Custom"); override fun toString() = label }
    private enum class TagStyle(private val label: String) { CARD("Card"), CLEAN("Clean"), OUTLINE("Outline"), MINIMAL("Minimal"); override fun toString() = label }
    private enum class TagColour(private val label: String) { SERVER("Server"), STATIC("Static"), HEALTH("Health"), BOX("Box"), RAINBOW("Rainbow"); override fun toString() = label }
    private enum class HealthText(private val label: String) { OFF("Off"), NUMBER("Number"), PERCENT("Percent"), BOTH("Current / Max"); override fun toString() = label }
    private enum class BarStyle(private val label: String) { FLAT("Flat"), GRADIENT("Gradient"), SEGMENTED("Segmented"), GLOW("Glow"); override fun toString() = label }
    private enum class Gear(private val label: String) { BOTH("Both"), ARMOUR("Armour"), ITEM("Held Item"); override fun toString() = label }
    private enum class Side(private val label: String) {
        LEFT("Left"), RIGHT("Right"), TOP("Top"), BOTTOM("Bottom");
        override fun toString() = label
        val upright get() = this == LEFT || this == RIGHT
    }

    private val box by BooleanSetting("Box", false, desc = "Draws a box around each player.")
    private val shape by SelectorSetting("Box Style", Shape.BOTH, desc = "How that box is drawn.").withDependency { box }
    private val lineWidth by NumberSetting("Line Width", 2.0, 0.5..5.0, 0.5, desc = "How thick the box's lines are.").withDependency { box && shape != Shape.FILLED }
    private val fillOpacity by NumberSetting("Fill Opacity", 25, 0..100, 1, desc = "How solid the box's faces are.", unit = "%").withDependency { box && shape != Shape.FULL }
    private val tint by SelectorSetting("Box Colour", BoxColour.RANK, desc = "Rank colours each box by the player's rank. Custom uses the colour below.")
    private val custom by ColorSetting("Custom Colour", Color(0xFF9B5CF6.toInt()), true, desc = "The box colour when Box Colour is set to Custom.").withDependency { tint == BoxColour.CUSTOM }
    private val plainColour by ColorSetting("Default Name Colour", Color(0xFFFFFFFF.toInt()), true, desc = "The box colour for players with no rank colour, when Box Colour is Rank.").withDependency { tint == BoxColour.RANK }
    private val tracers by BooleanSetting("Tracers", false, desc = "Draws a line from your crosshair to each player.")
    private val tracerWidth by NumberSetting("Tracer Width", 1.5, 0.5..5.0, 0.5, desc = "How thick that line is.").withDependency { tracers }
    private val tracerOpacity by NumberSetting("Tracer Opacity", 70, 5..100, 5, desc = "How solid that line is.", unit = "%").withDependency { tracers }
    private val fade by BooleanSetting("Fade With Distance", false, desc = "Makes boxes and tracers fainter the further away the player is.").withDependency { box || tracers }
    private val farOpacity by NumberSetting("Far Opacity", 30, 0..100, 5, desc = "How solid they still are at the edge of the range.", unit = "%").withDependency { (box || tracers) && fade }

    private val highlight by BooleanSetting("Highlight", false, desc = "Outlines each player's body, through walls too.")
    private val highlightColour by ColorSetting("Highlight Colour", Color(0xFF9B5CF6.toInt()), desc = "The colour of that outline.").withDependency { highlight }
    private val chams by BooleanSetting("Chams", false, desc = "Shows players behind walls as if the wall wasn't there.")
    private val flat by BooleanSetting("Chams Tint", false, desc = "Tints the players' bodies in one colour.").withDependency { chams }
    private val flatColour by ColorSetting("Tint Colour", Color(0xFF5AA9FF.toInt()), desc = "The colour Chams Tint uses.").withDependency { chams && flat }

    private val nametag by BooleanSetting("Nametag", true, desc = "Draws the client's own nametag over each player.")
    private val tagStyle by SelectorSetting("Nametag Style", TagStyle.CARD, desc = "How that tag is laid out.").withDependency { nametag }
    private val tagSide by SelectorSetting("Nametag Side", Side.TOP, desc = "Which side of the player the tag sits on.").withDependency { nametag }
    private val hideVanilla by BooleanSetting("Hide Vanilla Nametag", true, desc = "Hides Minecraft's own nametag so the two don't overlap.").withDependency { nametag }
    private val tagSize by NumberSetting("Nametag Size", 9.0, 5.0..24.0, 0.5, desc = "How large the tag is.").withDependency { nametag }
    private val tagShrink by BooleanSetting("Shrink With Distance", true, desc = "Makes tags smaller the further away the player is.").withDependency { nametag }
    private val tagColourMode by SelectorSetting("Nametag Colour", TagColour.SERVER, desc = "Server keeps the name's own colours, like rank and level. The other modes replace them.").withDependency { nametag }
    private val tagColour by ColorSetting("Nametag Text Colour", Color(0xFFFFFFFF.toInt()), true, desc = "The text colour when the mode above is Static.").withDependency { nametag && tagColourMode == TagColour.STATIC }
    private val tagPlate by ColorSetting("Nametag Plate", Color(0xB20D0D14.toInt()), true, desc = "The colour of the plate behind the tag.").withDependency { nametag && tagStyle == TagStyle.CARD }
    private val tagRadius by NumberSetting("Nametag Radius", 3.0, 0.0..12.0, 0.5, desc = "How rounded that plate's corners are.").withDependency { nametag && tagStyle == TagStyle.CARD }
    private val tagPadding by NumberSetting("Nametag Padding", 3.5, 0.0..12.0, 0.5, desc = "Space between the text and the edge of the plate.").withDependency { nametag && tagStyle == TagStyle.CARD }
    private val tagAccent by BooleanSetting("Nametag Bar", true, desc = "The thin coloured bar along the bottom of a Card nametag.").withDependency { nametag && tagStyle == TagStyle.CARD }
    private val tagOutline by ColorSetting("Nametag Outline Colour", Color(0xE6000000.toInt()), true, desc = "The outline round the letters of an Outline tag.").withDependency { nametag && tagStyle == TagStyle.OUTLINE }
    private val tagGap by NumberSetting("Nametag Gap", 4.0, 0.0..24.0, 0.5, desc = "How far from the player the tag floats.").withDependency { nametag }
    private val tagHead by BooleanSetting("Player Head", true, desc = "The player's face beside their name.").withDependency { nametag }
    private val tagLevel by BooleanSetting("Level In Nametag", true, desc = "Keeps their SkyBlock level in the tag.").withDependency { nametag }
    private val tagDistance by BooleanSetting("Distance In Nametag", false, desc = "Puts how far away they are in the tag.").withDependency { nametag }
    private val tagHealth by SelectorSetting("Health Text", HealthText.OFF, desc = "Whether their health is written in the tag, and in what form.").withDependency { nametag }
    private val tagReadout by ColorSetting("Nametag Readout Colour", Color(0xFFB0B0B8.toInt()), true, desc = "The colour of the distance and health text in the tag.").withDependency { nametag && (tagDistance || tagHealth != HealthText.OFF) }

    private val healthBar by BooleanSetting("Health Bar", false, desc = "Draws a health bar beside each player.")
    private val barSide by SelectorSetting("Health Bar Side", Side.LEFT, desc = "Which side of the player it sits on.").withDependency { healthBar }
    private val barStyle by SelectorSetting("Health Bar Style", BarStyle.GRADIENT, desc = "How the bar is drawn.").withDependency { healthBar }
    private val barThickness by NumberSetting("Health Bar Thickness", 3.5, 1.0..12.0, 0.5, desc = "How thick the bar is.").withDependency { healthBar }
    private val barLength by NumberSetting("Health Bar Length", 100, 20..100, 5, desc = "How long the bar is, as a percent of the player's height.", unit = "%").withDependency { healthBar }
    private val barGap by NumberSetting("Health Bar Gap", 3.0, 0.0..20.0, 0.5, desc = "How far the bar sits from the player.").withDependency { healthBar }
    private val barRadius by NumberSetting("Health Bar Radius", 1.75, 0.0..6.0, 0.25, desc = "How rounded its ends are.").withDependency { healthBar }
    private val barSegments by NumberSetting("Health Bar Segments", 10, 2..30, 1, desc = "How many notches it is divided into.").withDependency { healthBar && barStyle == BarStyle.SEGMENTED }
    private val barTrack by ColorSetting("Health Bar Track", Color(0xB20D0D14.toInt()), true, desc = "The colour of the empty part of the bar.").withDependency { healthBar }
    private val barBorder by BooleanSetting("Health Bar Border", true, desc = "A line around the bar.").withDependency { healthBar }
    private val barBorderColour by ColorSetting("Health Bar Border Colour", Color(0x59000000), true, desc = "The colour of that line.").withDependency { healthBar && barBorder }
    private val healthFull by ColorSetting("Health Full Colour", Color(0xFF3BE07A.toInt()), true, desc = "The colour at full health.").withDependency { healthBar || nametag }
    private val healthEmpty by ColorSetting("Health Empty Colour", Color(0xFFE23D3D.toInt()), true, desc = "The colour at low health.").withDependency { healthBar || nametag }
    private val barTrail by BooleanSetting("Damage Trail", true, desc = "A trailing mark showing the health that was just lost.").withDependency { healthBar }
    private val barTrailColour by ColorSetting("Damage Trail Colour", Color(0xC8FFFFFF.toInt()), true, desc = "The colour of that mark.").withDependency { healthBar && barTrail }
    private val barSmooth by BooleanSetting("Smooth Health", true, desc = "Slides the bar to its new value instead of jumping.").withDependency { healthBar }

    private val equipment by BooleanSetting("Equipment", false, desc = "Draws what each player is wearing and holding.")
    private val gearShown by SelectorSetting("Equipment Shows", Gear.BOTH, desc = "Whether the armour, the held item, or both are shown next to each player.").withDependency { equipment }
    private val gearSide by SelectorSetting("Armour Side", Side.RIGHT, desc = "Which side of the player their armour is shown on.").withDependency { equipment && gearShown != Gear.ITEM }
    private val itemSide by SelectorSetting("Held Item Side", Side.RIGHT, desc = "Which side of the player the item in their hand is shown on.").withDependency { equipment && gearShown != Gear.ARMOUR }
    private val equipMin by NumberSetting("Equip Min Size", 12, 6..40, 1, desc = "The smallest those icons are drawn.").withDependency { equipment }
    private val equipMax by NumberSetting("Equip Max Size", 20, 8..60, 1, desc = "The largest they are drawn.").withDependency { equipment }
    private val levelColour by ColorSetting("Level Colour", Color(0xFFFFD54A.toInt()), true, desc = "The colour of the level number drawn with the equipment. The level only shows in Ravengard.").withDependency { equipment }

    private val range by NumberSetting("Range", 64, 8..128, 1, desc = "How far away a player can be and still be drawn.", unit = "m")
    private val hideTeammates by BooleanSetting("Hide Teammates", true, desc = "Doesn't draw players on your team.")
    private val sightOnly by BooleanSetting("Line Of Sight Only", false, desc = "Boxes and tags only for players you can actually see.")
    private val markedOnly by BooleanSetting("Marked Players Only", false, desc = "Only players Murder Mystery has picked out, the murderer and the detective.")

    private const val FULL_SIZE_RANGE = 10.0
    private const val MIN_SCALE = 0.45
    private const val TEXT_H = 9
    private const val GEAR_GAP = 3f
    private const val ROW_GAP = 4f
    private const val BAR_SPEED = 9f
    private const val TRAIL_DRAIN = 0.55f
    // a player this much closer to the camera looks the same but is in front of every wall between
    private const val THROUGH = 0.03f
    private val GEAR_SLOTS = arrayOf(EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)

    private class Look(val colour: Int, val outline: Int, val through: Boolean, val tint: Int)
    private class Life(val current: Int, val max: Int, val fraction: Float)
    private class Bar {
        var max = 0
        var shown = -1f
        var trail = -1f
        var lastNanos = 0L
    }
    private class Run(val text: FormattedCharSequence, val colour: Int) {
        val width = mc.font.width(text)
    }
    private class Tag(val runs: List<Run>, val scale: Float, val inner: Int, val pad: Float) {
        val width get() = (inner + pad * 2) * scale
        val height get() = (TEXT_H + pad * 2) * scale
    }
    private class Part(val side: Side, val width: Float, val height: Float, val gap: Float, val draw: GuiGraphicsExtractor.(Float, Float) -> Unit)

    // read by the render mixins, and by EntityCulling's own thread through the glow check
    @Volatile private var looks: Map<Int, Look> = emptyMap()
    private val bars = HashMap<UUID, Bar>()
    private var ravengard = false

    init {
        on<TickStartEvent> {
            val self = mc.player ?: return@on run { looks = emptyMap() }
            ravengard = Places.inRavengard()
            looks = self.level().players().filter { it !== self && wanted(self, it) }.associate { it.id to look(self, it) }
        }

        on<WorldChangeEvent> {
            looks = emptyMap()
            bars.clear()
        }

        on<RenderExtractEvent> {
            if (!box && !tracers || mc.gui.hud.isHidden) return@on
            for ((player, look) in shown()) {
                val at = player.renderBoundingBox
                val distance = mc.gameRenderer.mainCamera().position().distanceTo(at.center)
                val solid = if (fade) 1f - (distance / range).coerceIn(0.0, 1.0).toFloat() * (1f - farOpacity / 100f) else 1f
                val colour = Color(look.colour).multiplyAlpha(solid)
                if (box) {
                    if (shape != Shape.FULL) drawFilledBox(at, colour.multiplyAlpha(fillOpacity / 100f))
                    if (shape != Shape.FILLED) drawWireFrameBox(at, colour, lineWidth.toFloat())
                }
                if (tracers) drawTracer(at.center, colour.multiplyAlpha(tracerOpacity / 100f), false, tracerWidth.toFloat())
            }
        }

        on<OverlayRenderEvent> {
            val self = mc.player ?: return@on
            if (!nametag && !healthBar && !equipment) return@on
            val view = ScreenProjection.current()
            shown().map { (player, look) -> Triple(player, look, self.getPosition(partialTick).distanceTo(player.renderBoundingBox.center)) }
                .sortedByDescending { it.third }
                .forEach { (player, look, distance) ->
                    val hit = player.renderBoundingBox
                    val rect = view.bounds(AABB(hit.minX, hit.minY, hit.minZ, hit.maxX, hit.maxY + 0.1, hit.maxZ)) ?: return@forEach
                    graphics.drawPlayer(player, look, rect, distance)
                }
        }
    }

    override fun onDisable() {
        looks = emptyMap()
        bars.clear()
        super.onDisable()
    }

    private fun wanted(self: LocalPlayer, player: Player): Boolean {
        if (self.distanceToSqr(player) > range.toDouble() * range || AntiBot.isBot(player)) return false
        if (hideTeammates && AntiBot.isTeammate(player)) return false
        return !markedOnly || MurderMystery.mark(player) != null
    }

    private fun look(self: LocalPlayer, player: Player): Look {
        val mark = MurderMystery.mark(player)?.second?.rgba
        val colour = mark ?: if (tint == BoxColour.CUSTOM) custom.rgba else nameColour(player) ?: plainColour.rgba
        return Look(
            colour,
            if (highlight) ARGB.opaque(mark ?: highlightColour.rgba) else 0,
            chams && !self.hasLineOfSight(player),
            if (chams && flat) ARGB.opaque(mark ?: flatColour.rgba) else 0
        )
    }

    private fun shown(): List<Pair<AbstractClientPlayer, Look>> {
        val self = mc.player ?: return emptyList()
        return self.level().players().mapNotNull { player ->
            val look = looks[player.id] ?: return@mapNotNull null
            if (player !is AbstractClientPlayer || sightOnly && !self.hasLineOfSight(player)) null else player to look
        }
    }

    // mixin hooks

    /** Vanilla's outline pass and EntityCulling both leave a glowing entity in. */
    @JvmStatic
    fun glows(entity: Entity): Boolean = looks[entity.id]?.let { entity is Player && (it.outline != 0 || it.through) } ?: false

    @JvmStatic
    fun extract(entity: Entity, state: EntityRenderState) {
        if (entity !is Player) return
        val look = looks[entity.id] ?: return
        if (look.outline != 0) state.outlineColor = look.outline
        // glows() said yes only to keep them from being culled
        else if (look.through && !entity.isCurrentlyGlowing) state.outlineColor = 0
        if (nametag && hideVanilla) state.nameTag = null
    }

    @JvmStatic
    fun tint(state: EntityRenderState, tint: Int): Int = (state as? AvatarRenderState)?.let { looks[it.id] }?.tint?.takeIf { it != 0 } ?: tint

    @JvmStatic
    fun throughWalls(state: EntityRenderState): Boolean = state is AvatarRenderState && looks[state.id]?.through == true

    @JvmStatic
    fun pullForward(pose: PoseStack) {
        pose.pushPose()
        pose.scale(THROUGH, THROUGH, THROUGH)
    }

    // names

    private class Letter(val style: Style, val code: Int)

    private fun letters(player: Player): List<Letter> {
        val letters = ArrayList<Letter>()
        player.displayName.visualOrderText.accept { _, style, code -> letters.add(Letter(style, code)) }
        return letters
    }

    private fun List<Letter>.plain() = buildString { for (letter in this@plain) appendCodePoint(letter.code) }

    private fun nameColour(player: Player): Int? {
        val letters = letters(player)
        val at = letters.plain().indexOf(player.gameProfile.name)
        return letters.getOrNull(at)?.style?.color?.value?.let { ARGB.opaque(it) }
    }

    /** Where a "[123] " level in front of the name ends, or 0 without one. */
    private fun levelEnd(text: String): Int {
        if (!text.startsWith("[")) return 0
        val close = text.indexOf(']')
        val inside = text.substring(1, max(1, close))
        return if (inside.any { it.isDigit() } && inside.none { it.isLetter() }) close + 1 else 0
    }

    // the overlay

    private fun life(player: Player): Life? {
        if (ravengard) {
            val current = ScoreboardUtils.belowNameHealth(mc.level, player)
            if (current < 0) return null
            val bar = bars.getOrPut(player.uuid) { Bar() }
            // the server never sends a maximum, so it is the most health they've been seen with
            bar.max = max(bar.max, current)
            return Life(current, bar.max, if (bar.max > 0) current.toFloat() / bar.max else 0f)
        }
        val health = player.health + player.absorptionAmount
        val most = max(player.maxHealth, health)
        return if (most <= 0f) null else Life(health.roundToInt(), most.roundToInt(), (health / most).coerceIn(0f, 1f))
    }

    private fun GuiGraphicsExtractor.drawPlayer(player: AbstractClientPlayer, look: Look, bounds: FloatArray, distance: Double) {
        val life = life(player)
        val left = max(bounds[0], 0f)
        val top = max(bounds[1], 0f)
        val right = min(bounds[2], guiWidth().toFloat())
        val bottom = min(bounds[3], guiHeight().toFloat())
        if (right <= left || bottom <= top) return

        val parts = ArrayList<Part>()
        if (healthBar && life != null) {
            val span = (if (barSide.upright) bottom - top else right - left) * barLength / 100f
            val thick = barThickness.toFloat()
            val bar = bars.getOrPut(player.uuid) { Bar() }
            advance(bar, life.fraction)
            if (span >= 4f) {
                val width = if (barSide.upright) thick else span
                val height = if (barSide.upright) span else thick
                parts.add(Part(barSide, width, height, barGap.toFloat()) { x, y -> drawBar(x, y, width, height, barSide.upright, bar) })
            }
        }
        if (equipment && bottom - top >= 3f) addGear(parts, player, (bottom - top) / 5f)
        val tag = if (nametag) tag(player, look, life, distance, (left + right) / 2) else null
        if (tag != null) parts.add(Part(tagSide, tag.width, tag.height, tagGap.toFloat()) { x, y -> drawTag(x, y, tag, player, look, life) })

        for (side in Side.entries) {
            val here = parts.filter { it.side == side }
            if (side.upright) {
                var out = 0f
                here.forEachIndexed { index, part ->
                    out += if (index == 0) part.gap else GEAR_GAP
                    val x = if (side == Side.LEFT) left - out - part.width else right + out
                    part.draw(this, x, (top + bottom - part.height) / 2)
                    out += part.width
                }
            } else {
                var x = (left + right - here.sumOf { it.width.toDouble() }.toFloat() - ROW_GAP * (here.size - 1)) / 2
                for (part in here) {
                    part.draw(this, x, if (side == Side.TOP) top - part.gap - part.height else bottom + part.gap)
                    x += part.width + ROW_GAP
                }
            }
        }
    }

    private fun addGear(parts: MutableList<Part>, player: AbstractClientPlayer, wanted: Float) {
        val slot = wanted.coerceIn(equipMin.toFloat(), max(equipMin, equipMax).toFloat())
        val level = if (ravengard) ScoreboardUtils.levelNumber(mc.level, player) else ""
        val first = if (level.isEmpty()) 0 else 1
        if (gearShown != Gear.ITEM) {
            val length = slot * (GEAR_SLOTS.size + first)
            parts.add(Part(gearSide, if (gearSide.upright) slot else length, if (gearSide.upright) length else slot, GEAR_GAP) { x, y ->
                fun at(index: Int) = if (gearSide.upright) x to y + slot * index else x + slot * index to y
                if (level.isNotEmpty()) scaled(x, y + slot * 0.2f, slot / 11f) { text(mc.font, level, 0, 0, levelColour.rgba, true) }
                GEAR_SLOTS.forEachIndexed { index, worn ->
                    val (itemX, itemY) = at(index + first)
                    scaled(itemX, itemY, slot / 16f) { item(player.getItemBySlot(worn), 0, 0) }
                }
            })
        }
        if (gearShown != Gear.ARMOUR) parts.add(Part(itemSide, slot, slot, GEAR_GAP) { x, y -> scaled(x, y, slot / 16f) { item(player.mainHandItem, 0, 0) } })
    }

    private fun tag(player: AbstractClientPlayer, look: Look, life: Life?, distance: Double, centreX: Float): Tag? {
        val letters = letters(player)
        val name = if (tagLevel) letters else letters.drop(levelEnd(letters.plain())).dropWhile { it.code == ' '.code }
        if (name.isEmpty()) return null
        val colour = when (tagColourMode) {
            TagColour.SERVER -> 0
            TagColour.STATIC -> tagColour.rgba
            TagColour.HEALTH -> life?.let { healthColour(it.fraction) } ?: tagColour.rgba
            TagColour.BOX -> look.colour
            TagColour.RAINBOW -> java.awt.Color.HSBtoRGB((System.currentTimeMillis() % 3600L) / 3600f + centreX / 900f, 1f, 1f)
        }
        val runs = ArrayList<Run>()
        runs.add(Run(sequence(name, colour == 0), if (colour == 0) -1 else colour))
        fun readout(text: String, argb: Int = tagReadout.rgba) = runs.add(Run(FormattedCharSequence.forward(text, Style.EMPTY), argb))
        if (life != null) when (tagHealth) {
            HealthText.NUMBER -> readout("${life.current}")
            HealthText.PERCENT -> readout("${(life.fraction * 100).roundToInt()}%")
            HealthText.BOTH -> readout("${life.current}/${life.max}")
            HealthText.OFF -> {}
        }
        if (tagDistance) readout("${distance.roundToInt()}m")
        MurderMystery.mark(player)?.let { (role, argb) -> readout(role, argb.rgba) }
        val shrink = if (tagShrink) max(MIN_SCALE, FULL_SIZE_RANGE / max(FULL_SIZE_RANGE, distance)) else 1.0
        val inner = runs.sumOf { it.width + 2 } - 2 + if (tagHead) TEXT_H + 2 else 0
        return Tag(runs, (tagSize / TEXT_H * shrink).toFloat(), inner, if (tagStyle == TagStyle.CARD) tagPadding.toFloat() else 0f)
    }

    private fun sequence(letters: List<Letter>, coloured: Boolean) = FormattedCharSequence { sink ->
        letters.withIndex().all { (index, letter) -> sink.accept(index, if (coloured) letter.style else letter.style.withColor(null as TextColor?), letter.code) }
    }

    private fun GuiGraphicsExtractor.drawTag(x: Float, y: Float, tag: Tag, player: AbstractClientPlayer, look: Look, life: Life?) {
        if (tagStyle == TagStyle.CARD) {
            val radius = tagRadius.toFloat()
            fine { roundedShadow(q(x), q(y), q(x + tag.width), q(y + tag.height), 0x80000000.toInt(), 20f, Corners(radius * FINE)) }
            rect(x, y, tag.width, tag.height, tagPlate.rgba, radius)
            if (tagAccent) rect(x + radius, y + tag.height - 1.5f, tag.width - radius * 2, 1.5f, life?.let { healthColour(it.fraction) } ?: look.colour, 0.75f)
        }
        scaled(x + tag.pad * tag.scale, y + tag.pad * tag.scale, tag.scale) {
            var pen = 0
            for (run in tag.runs) {
                when (tagStyle) {
                    TagStyle.OUTLINE -> {
                        for ((dx, dy) in OUTLINE_STEPS) text(mc.font, plain(run), pen + dx, 1 + dy, tagOutline.rgba, false)
                        text(mc.font, run.text, pen, 1, run.colour, false)
                    }
                    TagStyle.MINIMAL -> text(mc.font, run.text, pen, 1, ARGB.multiplyAlpha(run.colour, 0.82f), true)
                    else -> text(mc.font, run.text, pen, 1, run.colour, tagStyle == TagStyle.CLEAN)
                }
                pen += run.width + 2
            }
            if (tagHead) PlayerFaceExtractor.extractRenderState(this, player.skin, pen, 0, TEXT_H)
        }
    }

    private val OUTLINE_STEPS = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)

    private fun plain(run: Run) = FormattedCharSequence { sink -> run.text.accept { index, _, code -> sink.accept(index, Style.EMPTY, code) } }

    private fun healthColour(fraction: Float) = ARGB.srgbLerp(fraction.coerceIn(0f, 1f), healthEmpty.rgba, healthFull.rgba)

    private fun advance(bar: Bar, target: Float) {
        val now = System.nanoTime()
        val delta = if (bar.lastNanos == 0L) 0f else ((now - bar.lastNanos) / 1.0E9f).coerceIn(0f, 0.25f)
        bar.lastNanos = now
        bar.shown = if (bar.shown < 0f || !barSmooth) target else bar.shown + (target - bar.shown) * min(1f, delta * BAR_SPEED)
        bar.trail = when {
            bar.trail < 0f || !barTrail -> bar.shown
            target >= bar.trail -> target
            else -> max(bar.shown, bar.trail - delta * TRAIL_DRAIN)
        }
    }

    private fun GuiGraphicsExtractor.drawBar(x: Float, y: Float, width: Float, height: Float, upright: Boolean, bar: Bar) {
        val radius = min(barRadius.toFloat(), barThickness.toFloat() / 2)
        val full = bar.shown.coerceIn(0f, 1f)
        val tip = healthColour(full)
        rect(x, y, width, height, barTrack.rgba, radius)
        if (barTrail && bar.trail > full + 0.001f) portion(x, y, width, height, upright, bar.trail, barTrailColour.rgba, radius)
        if (full > 0.001f) when (barStyle) {
            BarStyle.FLAT -> portion(x, y, width, height, upright, full, tip, radius)
            BarStyle.GRADIENT -> fine {
                if (upright) roundedGradient(q(x), q(y + height * (1 - full)), q(x + width), q(y + height), tip, healthEmpty.rgba, GradientDirection.TOP_TO_BOTTOM, Corners(radius * FINE))
                else roundedGradient(q(x), q(y), q(x + width * full), q(y + height), healthEmpty.rgba, tip, GradientDirection.LEFT_TO_RIGHT, Corners(radius * FINE))
            }
            BarStyle.SEGMENTED -> {
                val step = (if (upright) height else width) / barSegments
                val cell = max(1f, step - 1f)
                for (i in 0 until barSegments) {
                    val lit = min(1f, full * barSegments - i)
                    if (lit <= 0f) break
                    val colour = healthColour((i + 1f) / barSegments)
                    if (upright) rect(x, y + height - (i + 1) * step + cell * (1 - lit), width, cell * lit, colour, radius)
                    else rect(x + i * step, y, cell * lit, height, colour, radius)
                }
            }
            BarStyle.GLOW -> {
                fine {
                    val start = if (upright) y + height * (1 - full) else y
                    roundedShadow(q(x), q(start), q(if (upright) x + width else x + width * full), q(y + height), tip, barThickness.toFloat() * FINE, Corners(radius * FINE))
                }
                portion(x, y, width, height, upright, full, tip, radius)
            }
        }
        if (barBorder) fine { roundedOutline(q(x), q(y), q(x + width), q(y + height), barBorderColour.rgba, FINE, radius * FINE) }
    }

    private fun GuiGraphicsExtractor.portion(x: Float, y: Float, width: Float, height: Float, upright: Boolean, part: Float, colour: Int, radius: Float) {
        if (upright) rect(x, y + height * (1 - part), width, height * part, colour, radius) else rect(x, y, width * part, height, colour, radius)
    }

    // Odin's rounded shapes take whole pixels; these boxes move in fractions, so they're drawn four times as big and shrunk
    private const val FINE = 4f

    private fun q(value: Float) = (value * FINE).roundToInt()

    private inline fun GuiGraphicsExtractor.fine(draw: GuiGraphicsExtractor.() -> Unit) = scaled(0f, 0f, 1 / FINE, draw)

    private fun GuiGraphicsExtractor.rect(x: Float, y: Float, width: Float, height: Float, colour: Int, radius: Float) =
        fine { roundedRect(q(x), q(y), q(x + width), q(y + height), colour, radius * FINE) }

    private inline fun GuiGraphicsExtractor.scaled(x: Float, y: Float, scale: Float, draw: GuiGraphicsExtractor.() -> Unit) {
        pose().pushMatrix()
        pose().translate(x, y)
        pose().scale(scale, scale)
        draw()
        pose().popMatrix()
    }
}
