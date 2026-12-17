package com.ashyaddon.features.dungeon

import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import net.minecraft.core.BlockPos

/** Read by the lever and button shape hooks in BlockStateBaseMixin. */
object FullBlock : Module(
    name = "(A) Full Block",
    category = Category.DUNGEON,
    description = "Gives levers and buttons a full block hitbox."
) {
    private val lever by BooleanSetting("Lever", true, desc = "Gives levers a full block hitbox so they're easier to click.")
    private val button by BooleanSetting("Button", true, desc = "Gives buttons a full block hitbox so they're easier to click.")
    private val ignoreDevice by BooleanSetting("Ignore Levers Device", true, desc = "Leaves the levers on the phase three lever device alone.")

    @JvmStatic
    fun levers() = enabled && lever

    @JvmStatic
    fun buttons() = enabled && button

    // the P3 lever device: x 56..64, y 131..136 on z 142
    @JvmStatic
    fun exempt(pos: BlockPos) = ignoreDevice && pos.z == 142 && pos.x in 56..64 && pos.y in 131..136
}
