package com.ashyaddon.features.slayer

import com.ashyaddon.utils.NickLookups
import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.OdinMod
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.itemId
import com.odtheking.odin.utils.noControlCodes
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.*
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.io.BufferedWriter
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors

/** Writes a boss fight to a file of its own: the packets that matter, a line a tick on where everything is, and what we decided. It only reads them. */
internal object FightLog {
    private const val KEEP = 20
    private const val NEAR = 24.0
    private const val SPOTS = 8
    private val folder = FabricLoader.getInstance().gameDir.resolve("logs").resolve("ashyaddon")
    private val disk = Executors.newSingleThreadExecutor { Thread(it, "AshyAddon fight log").apply { isDaemon = true } }
    private val particles = ConcurrentHashMap<String, ConcurrentLinkedQueue<String>>()
    // only touched on the disk thread
    private var out: BufferedWriter? = null
    private var name = ""
    private var startedAt = 0L
    private var ticks = 0
    @Volatile private var open = false

    fun start() {
        if (open) return
        name = "vampire-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))}.log"
        startedAt = System.nanoTime()
        ticks = 0
        particles.clear()
        val file = folder.resolve(name)
        disk.execute {
            Files.createDirectories(folder)
            val old = Files.list(folder).use { files -> files.filter { it.fileName.toString().startsWith("vampire-") }.sorted().toList() }
            old.dropLast(KEEP - 1).forEach { Files.delete(it) }
            out = Files.newBufferedWriter(file)
        }
        open = true
        write("START", "${LocalDateTime.now()}, we are entity ${mc.player?.id}; times are ms since this line, < is received and > is sent")
    }

    fun stop(why: String) {
        if (!open) return
        write("END", why)
        open = false
        disk.execute {
            out?.close()
            out = null
        }
        ashyMessage("Fight log saved to logs/ashyaddon/$name.")
    }

    /** Something we noticed or did, for the game log as well. */
    fun say(text: String) {
        OdinMod.logger.info(text)
        write("US", text)
    }

    fun tick(self: LocalPlayer, timers: BossTimers, mana: Int?, ping: Long) {
        if (!open) return
        // so it can be read during the fight, and a crash loses little
        if (ticks % 20 == 0) disk.execute { out?.flush() }
        for (type in particles.keys.toList()) particles.remove(type)?.let { write("<PARTICLES", "$type x${it.size} at ${it.take(SPOTS).joinToString(" | ")}") }
        val keys = self.input.keyPresses
        val pressed = listOf("W" to keys.forward, "A" to keys.left, "S" to keys.backward, "D" to keys.right, "jump" to keys.jump, "sneak" to keys.shift, "sprint" to keys.sprint)
            .filter { it.second }.joinToString("+") { it.first }
        val feet = BlockPos.containing(self.x, self.y - 0.2, self.z)
        val body = SlayerBoss.sightings().firstOrNull { it.part() == SlayerBoss.Part.BLOODFIEND && it.owned() }?.body()
        write("TICK", listOf(
            ticks++, "at ${at(self.position())}", "moving ${at(self.deltaMovement)}", if (self.onGround()) "ground" else "air", "look %.1f %.1f".format(self.yRot, self.xRot),
            "hp %.1f/%.1f".format(self.health, self.maxHealth), "mana $mana", "ping $ping", "slot ${self.inventory.selectedSlot} ${self.inventory.selectedItem.itemId}",
            "on ${block(self.level().getBlockState(feet))}", "keys $pressed", "crosshair ${crosshair(mc.hitResult)}",
            "boss ${body?.let { "${it.id} ${at(it.position())}" }}", "tag ${timers.at?.let(::at)} '${timers.text}'"
        ).joinToString("; "))
    }

    fun received(packet: Packet<*>) {
        if (!open) return
        val self = mc.player ?: return
        when (packet) {
            is ClientboundSetEntityMotionPacket -> if (packet.id() == self.id) write("<KNOCK", at(packet.movement()))
            is ClientboundExplodePacket -> write("<EXPLODE", "${at(packet.center())} radius ${packet.radius()}, pushes us ${packet.playerKnockback().map(::at).orElse("nowhere")}")
            is ClientboundPlayerPositionPacket -> write("<SETBACK", "$packet")
            is ClientboundPlayerRotationPacket -> write("<ROTATE", "$packet")
            is ClientboundDamageEventPacket -> if (packet.entityId() == self.id) write("<DAMAGE", "${packet.sourceType().registeredName} from entity ${packet.sourceCauseId()}, ${packet.sourcePosition().map(::at).orElse("no position")}")
            is ClientboundHurtAnimationPacket -> if (packet.id() == self.id) write("<HURT", "from ${packet.yaw()}")
            is ClientboundSetHealthPacket -> write("<HEALTH", "${packet.health}")
            is ClientboundUpdateAttributesPacket -> if (packet.entityId == self.id) write("<ATTRIBUTES", packet.values.joinToString { "${it.attribute().registeredName} ${it.base()} ${it.modifiers().map { one -> one.amount() }}" })
            is ClientboundSetHeldSlotPacket -> write("<SLOT", "${packet.slot()}")
            is ClientboundCooldownPacket -> write("<COOLDOWN", "${packet.cooldownGroup()} ${packet.duration()} ticks")
            is ClientboundSetTitleTextPacket -> write("<TITLE", packet.text().string.noControlCodes)
            is ClientboundSetSubtitleTextPacket -> write("<SUBTITLE", packet.text().string.noControlCodes)
            is ClientboundSystemChatPacket -> {
                val text = packet.content().string.noControlCodes
                // what other players say has no place in here
                if (packet.overlay()) write("<BAR", text) else if (": " !in text) write("<CHAT", text)
            }
            is ClientboundSoundPacket -> Vec3(packet.x, packet.y, packet.z).let {
                if (near(self, it)) write("<SOUND", "${packet.sound.registeredName} pitch ${packet.pitch} volume ${packet.volume} at ${at(it)}")
            }
            is ClientboundSoundEntityPacket -> write("<SOUND", "${packet.sound.registeredName} pitch ${packet.pitch} volume ${packet.volume} on entity ${packet.id}")
            is ClientboundAddEntityPacket -> Vec3(packet.x, packet.y, packet.z).let {
                if (near(self, it)) write("<SPAWN", "${BuiltInRegistries.ENTITY_TYPE.getKey(packet.type)} ${packet.id} at ${at(it)}")
            }
            // what heads armor stands wear is how the spring and the ichor are told apart
            is ClientboundSetEquipmentPacket -> for (one in packet.slots) {
                val textures = one.second.get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures") ?: continue
                write("<HEAD", "${NickLookups.skinHash(textures)} on ${packet.entity}")
            }
            is ClientboundLevelParticlesPacket -> Vec3(packet.x(), packet.y(), packet.z()).let {
                if (near(self, it)) particles.computeIfAbsent("${BuiltInRegistries.PARTICLE_TYPE.getKey(packet.particle().type)}") { ConcurrentLinkedQueue() }.add(at(it))
            }
            is ClientboundBlockUpdatePacket -> if (near(self, Vec3.atCenterOf(packet.pos))) write("<BLOCK", "${block(packet.blockState)} at ${packet.pos.toShortString()}")
            is ClientboundSectionBlocksUpdatePacket -> {
                val blocks = HashMap<String, MutableList<String>>()
                packet.runUpdates { pos, state -> if (near(self, Vec3.atCenterOf(pos))) blocks.getOrPut(block(state)) { ArrayList() }.add(pos.toShortString().replace(" ", "")) }
                for ((type, spots) in blocks) write("<BLOCKS", "$type x${spots.size} at ${spots.joinToString(" ")}")
            }
        }
    }

    fun sent(packet: Packet<*>) {
        if (!open) return
        when (packet) {
            is ServerboundMovePlayerPacket -> write(">MOVE", listOf(
                if (packet.hasPosition()) at(Vec3(packet.getX(0.0), packet.getY(0.0), packet.getZ(0.0))) else "same place",
                if (packet.hasRotation()) "look %.2f %.2f".format(packet.getYRot(0f), packet.getXRot(0f)) else "same look", if (packet.isOnGround) "ground" else "air"
            ).joinToString(", "))
            is ServerboundSetCarriedItemPacket -> write(">SLOT", "${packet.slot}")
            is ServerboundUseItemPacket -> write(">USE", "${packet.hand()}")
            is ServerboundUseItemOnPacket -> write(">USE ON", "${packet.hand()} ${packet.hitResult().blockPos.toShortString()}")
            is ServerboundInteractPacket -> write(">INTERACT", "entity ${packet.entityId()} ${packet.hand()}")
            is ServerboundAttackPacket -> write(">ATTACK", "entity ${packet.entityId()}")
            is ServerboundPlayerCommandPacket -> write(">COMMAND", "${packet.action}")
            is ServerboundPlayerInputPacket -> write(">INPUT", "${packet.input()}")
            is ServerboundAcceptTeleportationPacket -> write(">TELEPORTED", "${packet.id()}")
        }
    }

    private fun write(kind: String, text: String) {
        if (!open) return
        val line = "%.1f %s %s\n".format((System.nanoTime() - startedAt) / 1_000_000.0, kind, text)
        disk.execute { out?.write(line) }
    }

    private fun near(self: LocalPlayer, at: Vec3) = at.distanceTo(self.position()) <= NEAR

    private fun at(one: Vec3) = "%.3f %.3f %.3f".format(one.x, one.y, one.z)

    private fun block(state: BlockState) = BuiltInRegistries.BLOCK.getKey(state.block).path

    private fun crosshair(hit: HitResult?) = when (hit) {
        is EntityHitResult -> "entity ${hit.entity.id}"
        is BlockHitResult -> if (hit.type == HitResult.Type.MISS) "nothing" else "block ${hit.blockPos.toShortString()}"
        else -> "nothing"
    }
}
