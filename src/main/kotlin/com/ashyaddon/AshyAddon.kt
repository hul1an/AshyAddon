package com.ashyaddon

import com.ashyaddon.events.AshyEvents
import com.ashyaddon.features.combat.AimAssist
import com.ashyaddon.features.combat.AntiFireball
import com.ashyaddon.features.combat.AutoClicker
import com.ashyaddon.features.dungeon.AutoClose
import com.ashyaddon.features.dungeon.AutoLeap
import com.ashyaddon.features.dungeon.AutoP5
import com.ashyaddon.features.dungeon.BonzoHelper
import com.ashyaddon.features.dungeon.DeathTickTimer
import com.ashyaddon.features.dungeon.DungeonDoors
import com.ashyaddon.features.dungeon.DungeonEsp
import com.ashyaddon.features.dungeon.FullBlock
import com.ashyaddon.features.dungeon.SecretAura
import com.ashyaddon.features.dungeon.StormBow
import com.ashyaddon.features.dungeon.TrueSplits
import com.ashyaddon.features.dungeon.WitherAimbot
import com.ashyaddon.features.macros.AutoChest
import com.ashyaddon.features.macros.CommandShortcuts
import com.ashyaddon.features.macros.KeybindShortcuts
import com.ashyaddon.features.macros.SlotLock
import com.ashyaddon.features.misc.AntiBot
import com.ashyaddon.features.misc.AntiNicker
import com.ashyaddon.features.misc.AntiSwap
import com.ashyaddon.features.misc.ConfigProfiles
import com.ashyaddon.features.misc.FunnyChat
import com.ashyaddon.features.misc.GhostBlocksModule
import com.ashyaddon.features.misc.Privacy
import com.ashyaddon.features.movement.Blink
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
import com.ashyaddon.features.render.PlayerEsp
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
import com.ashyaddon.features.slayer.VampireMacro
import com.ashyaddon.features.slayer.VampireSurvival
import com.ashyaddon.features.variants.AshyArrowAlign
import com.ashyaddon.features.variants.AshyArrowsDevice
import com.ashyaddon.features.variants.AshyCamera
import com.ashyaddon.features.variants.AshyDungeonMap
import com.ashyaddon.features.variants.AshyLeapMenu
import com.ashyaddon.features.variants.AshySimonSays
import com.ashyaddon.gui.Menu
import com.ashyaddon.utils.ClickGuard
import com.ashyaddon.utils.GhostBlocks
import com.ashyaddon.utils.P3Sections
import com.ashyaddon.utils.SecretSignals
import com.ashyaddon.utils.ServerClock
import com.ashyaddon.utils.SilentSwap
import com.ashyaddon.utils.SlayerTracker
import com.ashyaddon.utils.SpiritLeap
import com.ashyaddon.utils.blink.PacketBlink
import com.ashyaddon.utils.blink.TickBlink
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.odtheking.odin.OdinMod
import com.odtheking.odin.config.ModuleConfig
import com.odtheking.odin.events.core.EventBus
import com.odtheking.odin.features.Module
import com.odtheking.odin.features.ModuleManager
import net.fabricmc.api.ClientModInitializer
import java.io.File

object AshyAddon : ClientModInitializer {

    /** Keeps our names apart from Odin's, which share one list. */
    const val PREFIX = "(A) "
    private const val CONFIG_NAME = "ashyaddon.json"

    /** Ours alone, so the features show in our own menu and not in Odin's. */
    val config by lazy { ModuleConfig(CONFIG_NAME) }

    val features: List<Module> = listOf(
        AimAssist, AntiFireball, AutoBandage, AutoClicker,
        AutoClose, BonzoHelper, DeathTickTimer, DungeonEsp, FullBlock, StormBow, WitherAimbot, TrueSplits, AutoP5, AutoLeap, DungeonDoors, SecretAura, AshyDungeonMap, AshyLeapMenu,
        AutoChest, CommandShortcuts, KeybindShortcuts, SlotLock, ChestStealer, CrownValue, HealSlots, InventoryCleaner, InventorySorter,
        Alerts, AntiBot, AntiNicker, AntiSwap, Privacy, ConfigProfiles, FunnyChat, GhostBlocksModule,
        Blink, Bunnyhop, FullStop, InventoryWalk, KeepSprint, MoveFixModule, NoPushOutOfBlocks, SafeWalk, Stasis, Timer, Velocity,
        HideAndSeek, MurderMystery,
        AspectRatio, ChatInGui, CustomCapeModule, FreelookModule, Fullbright, Info, MaskTimers, QolVisuals, ChestEsp, DamageTags, FreecamModule, ItemCompare, ItemRarity, Keybinds, MobEsp, PlayerEsp, ShowRotations, SpeedMeter, Trajectory,
        AntiShy, AutoGlyph, AutoHack, AutoJoey, AutoScribe, InfestedAura, LarvaAura, OdonataAura,
        AutoDialogue, CustomSounds, LowballChecker, Lowballer,
        SlayerQol, VampireMacro, VampireSurvival,
        AbilityGuard, RunStats,
        AshyArrowAlign, AshyArrowsDevice, AshySimonSays, AshyCamera
    )

    override fun onInitializeClient() {
        AshyEvents.install()
        listOf(ServerClock, SilentSwap, ClickGuard, GhostBlocks, SlayerTracker, SpiritLeap, P3Sections, SecretSignals, TickBlink, PacketBlink).forEach { EventBus.subscribe(it) }
        ConfigProfiles.modules = features
        runCatching { copyFromOdin() }.onFailure { OdinMod.logger.error("Couldn't copy AshyAddon's settings out of Odin's config", it) }
        ModuleManager.registerModules(config, *features.toTypedArray(), Menu)
    }

    // Odin drops settings it has no feature for the next time it saves, so any of ours in its file have to come out first
    private fun copyFromOdin() {
        val ours = File(OdinMod.configFile, "addons/$CONFIG_NAME")
        val odins = File(OdinMod.configFile, "odin-config.json")
        if (ours.exists() || !odins.isFile) return
        val saved = JsonParser.parseString(odins.readText()).asJsonArray.filter { it.asJsonObject["name"].asString.startsWith(PREFIX) }
        ours.parentFile.mkdirs()
        ours.writeText(GsonBuilder().setPrettyPrinting().create().toJson(saved))
    }
}
