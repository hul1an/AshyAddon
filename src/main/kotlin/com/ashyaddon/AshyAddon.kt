package com.ashyaddon

import com.ashyaddon.events.AshyEvents
import com.ashyaddon.features.combat.AimAssist
import com.ashyaddon.features.combat.AutoClicker
import com.ashyaddon.features.combat.Backtrack
import com.ashyaddon.features.combat.AntiFireball
import com.ashyaddon.features.combat.JumpReset
import com.ashyaddon.features.combat.WTap
import com.ashyaddon.features.dungeon.AutoClose
import com.ashyaddon.features.dungeon.AutoP5
import com.ashyaddon.features.dungeon.BonzoHelper
import com.ashyaddon.features.dungeon.DeathTickTimer
import com.ashyaddon.features.dungeon.DungeonEsp
import com.ashyaddon.features.dungeon.FullBlock
import com.ashyaddon.features.dungeon.StormBow
import com.ashyaddon.features.dungeon.TerminalAura
import com.ashyaddon.features.dungeon.TrueSplits
import com.ashyaddon.features.dungeon.WitherAimbot
import com.ashyaddon.features.dungeon.AutoLeap
import com.ashyaddon.features.dungeon.BloodCamp
import com.ashyaddon.features.dungeon.DungeonDoors
import com.ashyaddon.features.dungeon.SecretAura
import com.ashyaddon.features.housing.AntiKnockback
import com.ashyaddon.features.housing.CheatDetector
import com.ashyaddon.features.housing.Fly
import com.ashyaddon.features.housing.HClip
import com.ashyaddon.features.housing.Reach
import com.ashyaddon.features.housing.Speed
import com.ashyaddon.features.housing.VClip
import com.ashyaddon.features.macros.AutoChest
import com.ashyaddon.features.macros.AutoExperiment
import com.ashyaddon.features.macros.AutoHarp
import com.ashyaddon.features.macros.AutoJacobus
import com.ashyaddon.features.macros.AutoSell
import com.ashyaddon.features.macros.CommandShortcuts
import com.ashyaddon.features.macros.KeybindShortcuts
import com.ashyaddon.features.macros.SlotLock
import com.ashyaddon.features.misc.AntiBot
import com.ashyaddon.features.misc.AntiNicker
import com.ashyaddon.features.misc.AntiSwap
import com.ashyaddon.features.misc.AutoTool
import com.ashyaddon.features.misc.ConfigProfiles
import com.ashyaddon.features.misc.ConfigingBlocks
import com.ashyaddon.features.misc.FastPlace
import com.ashyaddon.features.misc.FunnyChat
import com.ashyaddon.features.misc.GhostBlocksModule
import com.ashyaddon.features.misc.Privacy
import com.ashyaddon.features.misc.PvpAutoplay
import com.ashyaddon.features.misc.SpeedMine
import com.ashyaddon.features.movement.Bunnyhop
import com.ashyaddon.features.movement.FullStop
import com.ashyaddon.features.movement.InventoryWalk
import com.ashyaddon.features.movement.KeepSprint
import com.ashyaddon.features.movement.MoveFixModule
import com.ashyaddon.features.movement.NoPushOutOfBlocks
import com.ashyaddon.features.movement.SafeWalk
import com.ashyaddon.features.movement.Stasis
import com.ashyaddon.features.movement.Timer
import com.ashyaddon.features.movement.Velocity
import com.ashyaddon.features.partygames.HideAndSeek
import com.ashyaddon.features.partygames.MurderMystery
import com.ashyaddon.features.ravenguard.AbilityGuard
import com.ashyaddon.features.ravenguard.Alerts
import com.ashyaddon.features.ravenguard.AutoBandage
import com.ashyaddon.features.ravenguard.ChestStealer
import com.ashyaddon.features.ravenguard.CrownValue
import com.ashyaddon.features.ravenguard.HealSlots
import com.ashyaddon.features.ravenguard.InventoryCleaner
import com.ashyaddon.features.ravenguard.InventorySorter
import com.ashyaddon.features.ravenguard.ItemCompare
import com.ashyaddon.features.ravenguard.ItemRarity
import com.ashyaddon.features.ravenguard.RunStats
import com.ashyaddon.features.render.AspectRatio
import com.ashyaddon.features.render.ChatInGui
import com.ashyaddon.features.render.ChestEsp
import com.ashyaddon.features.render.CustomCapeModule
import com.ashyaddon.features.render.DamageTags
import com.ashyaddon.features.render.FreecamModule
import com.ashyaddon.features.render.FreelookModule
import com.ashyaddon.features.render.Fullbright
import com.ashyaddon.features.render.Info
import com.ashyaddon.features.render.Keybinds
import com.ashyaddon.features.render.MaskTimers
import com.ashyaddon.features.render.MobEsp
import com.ashyaddon.features.render.QolVisuals
import com.ashyaddon.features.render.ShowRotations
import com.ashyaddon.features.render.SpeedMeter
import com.ashyaddon.features.render.Trajectory
import com.ashyaddon.features.rift.AntiShy
import com.ashyaddon.features.rift.AutoGlyph
import com.ashyaddon.features.rift.AutoHack
import com.ashyaddon.features.rift.AutoJoey
import com.ashyaddon.features.rift.AutoScribe
import com.ashyaddon.features.rift.InfestedAura
import com.ashyaddon.features.rift.LarvaAura
import com.ashyaddon.features.rift.OdonataAura
import com.ashyaddon.features.skyblock.AutoDialogue
import com.ashyaddon.features.skyblock.CustomSounds
import com.ashyaddon.features.skyblock.LowballChecker
import com.ashyaddon.features.skyblock.Lowballer
import com.ashyaddon.features.slayer.SlayerQol
import com.ashyaddon.features.variants.AshyArrowAlign
import com.ashyaddon.features.variants.AshyArrowsDevice
import com.ashyaddon.features.variants.AshyCamera
import com.ashyaddon.features.variants.AshyLeapMenu
import com.ashyaddon.features.variants.AshySimonSays
import com.ashyaddon.features.variants.AshyTerminalSolver
import com.ashyaddon.features.variants.AshyDungeonMap
import com.ashyaddon.utils.GhostBlocks
import com.ashyaddon.utils.HypixelGame
import com.ashyaddon.utils.ServerClock
import com.ashyaddon.utils.SilentSwap
import com.ashyaddon.utils.ClickGuard
import com.ashyaddon.utils.SlayerTracker
import com.ashyaddon.utils.SpiritLeap
import com.odtheking.odin.events.core.EventBus
import com.odtheking.odin.features.Module
import com.odtheking.odin.features.ModuleManager
import com.odtheking.odin.features.impl.boss.ArrowAlign
import com.odtheking.odin.features.impl.boss.ArrowsDevice
import com.odtheking.odin.features.impl.boss.SimonSays
import com.odtheking.odin.features.impl.boss.TerminalSolver
import com.odtheking.odin.features.impl.dungeon.LeapMenu
import com.odtheking.odin.features.impl.dungeon.map.DungeonMap
import com.odtheking.odin.features.impl.render.Camera
import net.fabricmc.api.ClientModInitializer

object AshyAddon : ClientModInitializer {

    /** Our variant -> the Odin module it copies; the click GUI lists it straight under that module. */
    private val variants: Map<Module, Module> = mapOf(
        AshyArrowAlign to ArrowAlign,
        AshyArrowsDevice to ArrowsDevice,
        AshySimonSays to SimonSays,
        AshyTerminalSolver to TerminalSolver,
        AshyLeapMenu to LeapMenu,
        AshyCamera to Camera,
        AshyDungeonMap to DungeonMap
    )

    private val modules: List<Module> = listOf(
        AimAssist, AntiFireball, AutoBandage, JumpReset, WTap, AutoClicker, Backtrack,
        AutoClose, BonzoHelper, DeathTickTimer, DungeonEsp, FullBlock, StormBow, TerminalAura, WitherAimbot, TrueSplits, AutoP5, AutoLeap, BloodCamp, DungeonDoors, SecretAura,
        AntiKnockback, CheatDetector, HClip, VClip, Fly, Speed, Reach,
        AutoChest, AutoExperiment, CommandShortcuts, KeybindShortcuts, SlotLock, AutoHarp, AutoJacobus, AutoSell, ChestStealer, CrownValue, HealSlots, InventoryCleaner, InventorySorter,
        Alerts, AntiBot, AntiNicker, AntiSwap, Privacy, ConfigProfiles, AutoTool, ConfigingBlocks, FastPlace, FunnyChat, GhostBlocksModule, PvpAutoplay, SpeedMine,
        Bunnyhop, FullStop, InventoryWalk, KeepSprint, MoveFixModule, NoPushOutOfBlocks, SafeWalk, Stasis, Timer, Velocity,
        HideAndSeek, MurderMystery,
        AspectRatio, ChatInGui, CustomCapeModule, FreelookModule, Fullbright, Info, MaskTimers, QolVisuals, ChestEsp, DamageTags, FreecamModule, ItemCompare, ItemRarity, Keybinds, MobEsp, ShowRotations, SpeedMeter, Trajectory,
        AntiShy, AutoGlyph, AutoHack, AutoJoey, AutoScribe, InfestedAura, LarvaAura, OdonataAura,
        AutoDialogue, CustomSounds, LowballChecker, Lowballer,
        SlayerQol,
        AbilityGuard, RunStats
    )

    override fun onInitializeClient() {
        AshyEvents.install()
        listOf(ServerClock, SilentSwap, ClickGuard, HypixelGame, GhostBlocks, SlayerTracker, SpiritLeap).forEach { EventBus.subscribe(it) }
        // Odin's config, so the modules show in Odin's own click GUI; registering reloads it, which restores their settings
        ConfigProfiles.modules = modules + variants.keys
        ModuleManager.registerModules(ModuleManager.odinConfig, *(modules + variants.keys).toTypedArray())
    }

    @JvmStatic
    fun placeVariants(sorted: List<Module>): List<Module> {
        val under = variants.entries.groupBy({ it.value }, { it.key })
        val placed = sorted.filter { variants[it]?.let { original -> original in sorted } != true }
        return placed.flatMap { module -> listOf(module) + under[module].orEmpty().filter { it in sorted } }
    }
}
