package com.ashyaddon.features.render

import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module

/** Read by SilentAim when it shapes the local player's model. */
object ShowRotations : Module(
    name = "(A) Show Rotations",
    category = Category.RENDER,
    description = "Shows where the client is really facing server side on your own model.",
    toggled = true
)
