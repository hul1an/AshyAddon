package com.ashyaddon.utils

import com.odtheking.odin.OdinMod.mc

object HypixelGame {
    fun onHypixel() = mc.currentServer?.ip?.lowercase()?.contains("hypixel") == true
}
