package com.ashyaddon

import com.odtheking.odin.features.Category

// Odin's own panels sit at y 10, x 10..690; ours continue the row.
object Categories {
    val COMBAT = Category.custom("Combat", 860, 10)
    val MOVEMENT = Category.custom("Movement", 1030, 10)
    val MACROS = Category.custom("Macros", 1200, 10)
    val MISC = Category.custom("Misc", 1370, 10)
    val ASHY_DUNGEON = Category.custom("Ashy Dungeon", 1540, 10)
    val RIFT = Category.custom("Rift", 860, 300)
    val SLAYER = Category.custom("Slayer", 1030, 300)
    val RAVENGUARD = Category.custom("Ravenguard", 1200, 300)
    // hidden: nothing in it is registered in AshyAddon, and Odin skips empty panels
    val HOUSING = Category.custom("Housing", 1370, 300)
}
