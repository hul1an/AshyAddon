package com.ashyaddon.features.skyblock

import com.ashyaddon.utils.ItemTags
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.events.core.onSend
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.ambient.Bat

/** Swaps the sounds the server plays for these with any vanilla sound, named by its id. */
object CustomSounds : Module(
    name = "(A) Custom Sounds",
    category = Category.SKYBLOCK,
    description = "Your own sounds for etherwarps, item abilities and bats."
) {
    private val warpSound by StringSetting("Etherwarp Sound", "", 64, desc = "Plays when an etherwarp lands, in place of the normal sound. A sound id such as entity.experience_orb.pickup; blank keeps the normal one.", placeholder = "entity.experience_orb.pickup")
    private val warpPitch by NumberSetting("Etherwarp Pitch", 1.0, 0.5..2.0, 0.05, desc = "How high the etherwarp sound plays. 1 is normal.", unit = "x").withDependency { warpSound.isNotBlank() }
    private val teleportSound by StringSetting("Teleport Sound", "", 64, desc = "Plays when the Aspect of the Void teleports you without sneaking, in place of the normal sound.", placeholder = "entity.experience_orb.pickup")
    private val teleportPitch by NumberSetting("Teleport Pitch", 1.0, 0.5..2.0, 0.05, desc = "How high the teleport sound plays. 1 is normal.", unit = "x").withDependency { teleportSound.isNotBlank() }
    private val bladeSound by StringSetting("Wither Blade Sound", "", 64, desc = "Plays when a Hyperion, Astraea, Valkyrie or Scylla uses its ability, in place of the explosion.", placeholder = "entity.experience_orb.pickup")
    private val bladePitch by NumberSetting("Wither Blade Pitch", 1.0, 0.5..2.0, 0.05, desc = "How high the wither blade sound plays. 1 is normal.", unit = "x").withDependency { bladeSound.isNotBlank() }
    private val boomSound by StringSetting("Superboom Sound", "", 64, desc = "Plays when a Superboom or Infinityboom TNT blows a wall, in place of the explosion.", placeholder = "entity.experience_orb.pickup")
    private val boomPitch by NumberSetting("Superboom Pitch", 1.0, 0.5..2.0, 0.05, desc = "How high the superboom sound plays. 1 is normal.", unit = "x").withDependency { boomSound.isNotBlank() }
    private val batSound by StringSetting("Bat Death Sound", "", 64, desc = "Plays when a bat dies, in place of the normal sound.", placeholder = "entity.experience_orb.pickup")
    private val batPitch by NumberSetting("Bat Death Pitch", 1.0, 0.5..2.0, 0.05, desc = "How high the bat death sound plays. 1 is normal.", unit = "x").withDependency { batSound.isNotBlank() }

    // the etherwarp landing is an ender dragon hurt played this low
    private const val WARP_SOUND_MAX_PITCH = 0.75f
    private const val USE_MS = 1000L
    private const val EXPLOSION_MS = 1500L
    private const val RANGE_SQ = 256.0
    // entity event id for a death animation
    private const val DEATH_EVENT: Byte = 3
    private val DRAGON_HURT = SoundEvents.ENDER_DRAGON_HURT.location()
    private val ENDERMAN_TELEPORT = SoundEvents.ENDERMAN_TELEPORT.location()
    private val EXPLODE = SoundEvents.GENERIC_EXPLODE.value().location()
    private val BAT_DEATH = SoundEvents.BAT_DEATH.location()
    private val WANDS = setOf("ASPECT_OF_THE_VOID", "ASPECT_OF_THE_END")

    @Volatile private var wandUsedAt = 0L
    @Volatile private var bladeUsedAt = 0L
    @Volatile private var boomUsedAt = 0L
    @Volatile private var explosionSounded = true

    init {
        onSend<ServerboundUseItemPacket> { used(use = true) }
        onSend<ServerboundUseItemOnPacket> { used(use = false) }
        onSend<ServerboundPlayerActionPacket> { if (action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) used(use = false) }
        onReceive<ClientboundSoundPacket> { if (replace(this)) it.cancel() }
        onReceive<ClientboundSoundEntityPacket> { if (batSound.isNotBlank() && sound.value().location() == BAT_DEATH) it.cancel() }
        onReceive<ClientboundEntityEventPacket> {
            if (eventId != DEATH_EVENT || batSound.isBlank()) return@onReceive
            mc.execute { if (mc.level?.let { level -> getEntity(level) } is Bat) play(batSound, batPitch) }
        }
    }

    private fun used(use: Boolean) {
        val held = mc.player?.mainHandItem ?: return
        val name = held.hoverName.string.lowercase()
        val now = System.currentTimeMillis()
        when {
            use && ItemTags.skyblockId(held) in WANDS -> wandUsedAt = now
            use && listOf("hyperion", "astraea", "valkyrie", "scylla").any { it in name } -> {
                bladeUsedAt = now
                explosionSounded = false
            }
            listOf("superboom", "infinityboom", "infiniboom").any { it in name } -> {
                boomUsedAt = now
                explosionSounded = false
            }
        }
    }

    /** True when [packet]'s sound is one of ours and the server's should be dropped. */
    private fun replace(packet: ClientboundSoundPacket): Boolean {
        val id = packet.sound.value().location()
        val now = System.currentTimeMillis()
        return when {
            warpSound.isNotBlank() && id == DRAGON_HURT && packet.pitch < WARP_SOUND_MAX_PITCH -> play(warpSound, warpPitch)
            teleportSound.isNotBlank() && id == ENDERMAN_TELEPORT && now - wandUsedAt < USE_MS && near(packet) && mc.player?.isShiftKeyDown == false ->
                play(teleportSound, teleportPitch)
            bladeSound.isNotBlank() && id == ENDERMAN_TELEPORT && now - bladeUsedAt < EXPLOSION_MS && near(packet) -> explosion(bladeSound, bladePitch)
            id == EXPLODE && near(packet) -> {
                val blade = now - bladeUsedAt < EXPLOSION_MS
                val boom = now - boomUsedAt < EXPLOSION_MS
                val bladeLatest = blade && (!boom || bladeUsedAt >= boomUsedAt)
                when {
                    bladeLatest && bladeSound.isNotBlank() -> explosion(bladeSound, bladePitch)
                    !bladeLatest && boom && boomSound.isNotBlank() -> explosion(boomSound, boomPitch)
                    else -> false
                }
            }
            batSound.isNotBlank() && id == BAT_DEATH -> true
            else -> false
        }
    }

    // a wither blade sends both a teleport and an explosion; only the first gets the sound
    private fun explosion(sound: String, pitch: Double): Boolean {
        if (!explosionSounded) {
            explosionSounded = true
            play(sound, pitch)
        }
        return true
    }

    private fun near(packet: ClientboundSoundPacket) = (mc.player?.distanceToSqr(packet.x, packet.y, packet.z) ?: Double.MAX_VALUE) <= RANGE_SQ

    private fun play(sound: String, pitch: Double): Boolean {
        val id = Identifier.tryParse(sound.trim()) ?: return false
        mc.execute { mc.soundManager.play(SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id), pitch.toFloat())) }
        return true
    }
}
