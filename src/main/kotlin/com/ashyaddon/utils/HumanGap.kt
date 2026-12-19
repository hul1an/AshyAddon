package com.ashyaddon.utils

import kotlin.math.roundToLong
import kotlin.random.Random

/** Milliseconds to the next click at about [cps] a second, off the beat by up to a quarter either way. */
internal fun humanGap(cps: Double): Long = (1000 / cps * (1 + (Random.nextDouble() + Random.nextDouble() - 1) * 0.25)).roundToLong()
