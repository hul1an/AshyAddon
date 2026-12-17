package com.ashyaddon.features.slayer

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.SlayerBoss
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.network.protocol.game.ServerboundAttackPacket

object SlayerQol : Module(
    name = "(A) Slayer QoL",
    category = Categories.SLAYER,
    description = "Deploys your orb, swaps blaze daggers, casts Soulcry and plays the Voidgloom hit phase."
) {
    private val autoOrb by BooleanSetting("Auto Place Orb", false, desc = "Drops a deployable at the start of every slayer boss. Costs mana or orb charge each time.")
    private val orbItem by StringSetting("Orb Item", "", 64, desc = "Which deployable, by SkyBlock id. Empty takes whatever deployable is in your hotbar.", placeholder = "").withDependency { autoOrb }

    private val daggers by BooleanSetting("Auto Dagger Swap", true, desc = "Swaps to the dagger the Inferno Demonlord's shield needs.")
    private val cycle by BooleanSetting("Cycle Attunement", true, desc = "Right clicks to change the dagger's attunement.").withDependency { daggers }
    private val aggressive by BooleanSetting("Aggressive", false, desc = "Swaps to the dagger even when you're holding something else.").withDependency { daggers }

    private val soulcry by BooleanSetting("Auto Soulcry", true, desc = "Uses Soulcry for you while you fight.")
    private val cooldown by NumberSetting("Soulcry Cooldown", 4.0, 1.0..10.0, 0.1, desc = "How long to wait between uses.", unit = "s").withDependency { soulcry }
    private val hitPhase by BooleanSetting("Auto Hit Phase", true, desc = "Shoots the Voidgloom's hit shield down and swaps weapons for each phase.")
    private val bow by StringSetting("Hit Phase Weapon", "TERMINATOR", 64, desc = "The weapon for the hit phase, by SkyBlock id.", placeholder = "").withDependency { hitPhase }
    private val melee by StringSetting("Damage Phase Weapon", "ATOMSPLIT_KATANA", 64, desc = "The weapon for the damage phase, by SkyBlock id.", placeholder = "").withDependency { hitPhase }

    private val orb = AutoOrb({ autoOrb }, { orbItem })
    private val swap = AutoDaggerSwap({ cycle }, { aggressive })
    private val cry = AutoSoulcry { cooldown }
    private val phases = AutoHitPhase({ bow }, { melee }, cry)

    init {
        on<TickStartEvent> {
            orb.tick()
            val deploying = orb.busy()
            if (daggers) swap.tick(deploying) else swap.reset()
            if (hitPhase) phases.tick(seraph(), deploying) else phases.reset()
            if (soulcry) cry.tick(deploying) else cry.reset()
        }
        on<PacketEvent.Send> {
            orb.sawPacket(packet)
            swap.sawPacket(packet)
            cry.sawPacket(packet)
            (packet as? ServerboundAttackPacket)?.let {
                swap.sawAttack(it.entityId())
                cry.sawAttack()
            }
        }
        on<WorldChangeEvent> { resetAll() }
    }

    override fun onDisable() {
        resetAll()
        super.onDisable()
    }

    private fun resetAll() {
        orb.reset()
        swap.reset()
        cry.reset()
        phases.reset()
    }

    private fun seraph() = SlayerBoss.sightings().firstOrNull { it.part() == SlayerBoss.Part.SERAPH && it.mine() }
}
