package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.NickLookups
import com.ashyaddon.utils.ashyMessage
import com.mojang.authlib.GameProfile
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.events.core.onSend
import com.odtheking.odin.features.Module
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket
import net.minecraft.network.protocol.game.ServerboundInteractPacket
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * A name whose Mojang owner isn't the uuid in the lobby is a nick. The real account is guessed from the
 * nick's own uuid, who else wears the same rare skin, and who last bought the SkyBlock items they carry.
 */
object AntiNicker : Module(
    name = "(A) Anti Nicker",
    category = Categories.MISC,
    description = "Says in chat who in your lobby is nicked, and who they probably are."
) {
    private val realNames by BooleanSetting("Find Real Names", true, desc = "Guesses who a nicked player really is from who last bought the items they wear or show.")

    private val VALID_NAME = Regex("[A-Za-z0-9_]{3,16}")
    // skins worn by more players than this say nothing about who wears it
    private const val RARE_SKIN = 25
    private const val MENU_WINDOW_MS = 5000L
    private const val ITEMS_TO_AGREE = 2
    private val worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("ashyaddon-antinick").daemon(true).factory())

    private val checked = ConcurrentHashMap<String, Boolean>()
    private val nicked = ConcurrentHashMap<UUID, String>()
    private val announced = ConcurrentHashMap.newKeySet<String>()
    private val itemBuyers = ConcurrentHashMap<UUID, MutableMap<String, String>>()
    private val identified = ConcurrentHashMap.newKeySet<UUID>()
    private val weakSaid = ConcurrentHashMap.newKeySet<UUID>()
    private val skins = ConcurrentHashMap<UUID, String>()
    private var menuTarget: UUID? = null
    private var menuTargetName = ""
    private var menuTargetAt = 0L
    private var sweep = 0

    init {
        on<WorldChangeEvent> {
            announced.clear()
            menuTarget = null
        }

        on<TickEvent.End> {
            if (++sweep % 20 != 0) return@on
            val self = mc.player ?: return@on
            val connection = mc.connection ?: return@on
            val fresh = HashMap<String, UUID>()
            for (info in connection.onlinePlayers) {
                consider(info.profile.id, info.profile.name, self.uuid, fresh)
                rememberSkin(info.profile.id, info.profile)
            }
            for (player in level.players()) {
                if (!person(player)) continue
                consider(player.uuid, player.gameProfile.name, self.uuid, fresh)
                rememberSkin(player.uuid, player.gameProfile)
                val nick = nicked[player.uuid]
                if (nick != null && realNames) lookUpItems(player.uuid, nick, equipped(player))
            }
            for ((id, name) in nicked) if (connection.getPlayerInfo(id) != null || level.getPlayerByUUID(id) != null) announce(name)
            if (fresh.isNotEmpty()) worker.execute { check(fresh) }
        }

        onSend<ServerboundInteractPacket> {
            val player = mc.level?.getEntity(entityId()) as? Player ?: return@onSend
            if (player === mc.player) return@onSend
            menuTarget = player.uuid
            menuTargetName = player.gameProfile.name
            menuTargetAt = System.currentTimeMillis()
            if (realNames) lookUpItems(player.uuid, nicked[player.uuid] ?: menuTargetName, equipped(player))
        }

        // the profile menu that opens after clicking a player shows their gear
        onReceive<ClientboundContainerSetContentPacket> {
            val target = menuTarget ?: return@onReceive
            if (System.currentTimeMillis() - menuTargetAt > MENU_WINDOW_MS || !realNames) return@onReceive
            menuTarget = null
            val shown = items()
            val items = ArrayList<String>()
            // the last 36 slots are the viewer's own inventory
            for (i in 0 until maxOf(0, shown.size - 36)) NickLookups.addItemUuid(shown[i], items)
            if (items.isNotEmpty()) lookUpItems(target, nicked[target] ?: menuTargetName, items)
        }
    }

    private fun consider(id: UUID?, name: String?, self: UUID, fresh: MutableMap<String, UUID>) {
        // version 2 uuids are server-side NPCs
        if (id == null || name == null || id == self || id.version() == 2 || !VALID_NAME.matches(name)) return
        if (checked.putIfAbsent("${name.lowercase()}|$id", false) == null) fresh[name] = id
    }

    private fun person(player: Player): Boolean {
        val id = player.uuid
        if (player === mc.player || id.version() == 2 || !VALID_NAME.matches(player.gameProfile.name)) return false
        if (id.version() == 4) return true
        return player.tickCount >= 10 && mc.connection?.getPlayerInfo(id) != null
    }

    private fun equipped(player: Player): List<String> =
        ArrayList<String>().also { out -> EquipmentSlot.entries.forEach { NickLookups.addItemUuid(player.getItemBySlot(it), out) } }

    private fun rememberSkin(id: UUID?, profile: GameProfile?) {
        if (id == null || profile == null) return
        NickLookups.skinHash(profile.properties().get("textures"))?.let { skins[id] = it }
    }

    private fun check(players: Map<String, UUID>) {
        for (batch in players.keys.toList().chunked(10)) {
            val owners = runCatching { NickLookups.mojangOwners(batch) }.getOrElse {
                batch.forEach { checked.remove("${it.lowercase()}|${players[it]}") }
                null
            } ?: continue
            for (name in batch) {
                val id = players.getValue(name)
                val owner = owners[name.lowercase()]
                if (owner == NickLookups.compact(id)) continue
                // Mojang's bulk lookup misses some accounts, so ask a second source before calling it a nick
                val second = NickLookups.craftyOwner(name)
                if (second == NickLookups.compact(id)) continue
                checked["${name.lowercase()}|$id"] = true
                nicked[id] = name
                mc.execute { announce(name) }
                if (realNames) {
                    ownAccount(id, name)
                    skinSearch(id, name, owner ?: second)
                }
            }
        }
    }

    private fun announce(name: String) {
        if (enabled && announced.add(name.lowercase())) ashyMessage("$name is nicked!")
    }

    private fun ownAccount(id: UUID, nick: String) {
        val real = NickLookups.mojangName(NickLookups.compact(id)) ?: return
        if (!real.equals(nick, true) && identified.add(id)) mc.execute { ashyMessage("$nick is $real (their account's own name)") }
    }

    private fun skinSearch(id: UUID, nick: String, nameOwner: String?) {
        val hash = skins[id] ?: return
        if (nameOwner != null && hash == NickLookups.currentSkin(nameOwner)) return
        val self = NickLookups.compact(id)
        val now = NickLookups.skinWearers(hash, RARE_SKIN).mapNotNull { player ->
            val uuid = NickLookups.compact(player.get("uuid").asString)
            if (uuid != self && uuid != nameOwner && hash == NickLookups.currentSkin(uuid)) player.get("username").asString else null
        }
        if (now.isEmpty()) return
        val said = if (now.size == 1) "$nick is probably ${now[0]} (wears the same skin right now)"
        else "$nick's skin is worn right now by ${now.take(3).joinToString(", ")}"
        mc.execute { ashyMessage(said) }
    }

    private fun lookUpItems(player: UUID, nick: String, items: List<String>) {
        if (player in identified || items.isEmpty()) return
        val seen = itemBuyers.getOrPut(player) { ConcurrentHashMap() }
        val fresh = items.filter { seen.putIfAbsent(it, "") == null }
        if (fresh.isEmpty()) return
        worker.execute {
            for (item in fresh) seen[item] = NickLookups.lastBuyer(item) ?: ""
            tally(player, nick, seen)
        }
    }

    private fun tally(player: UUID, nick: String, seen: Map<String, String>) {
        if (!nicked.containsKey(player) || player in identified) return
        val votes = seen.values.filter { it.isNotEmpty() && it != NickLookups.compact(player) }.groupingBy { it }.eachCount()
        val agreed = votes.entries.firstOrNull { it.value >= ITEMS_TO_AGREE }
        if (agreed != null && identified.add(player)) {
            val said = NickLookups.mojangName(agreed.key) ?: agreed.key
            mc.execute { ashyMessage("$nick is probably $said (last bought ${agreed.value} of the items they have)") }
            return
        }
        if (seen.size == 1 && votes.size == 1 && weakSaid.add(player)) {
            val buyer = votes.keys.first()
            val said = NickLookups.mojangName(buyer) ?: buyer
            mc.execute { ashyMessage("$nick might be $said (last bought the only item they have, so a weak guess)") }
        }
    }

    fun isNicked(id: UUID) = enabled && nicked.containsKey(id)
}
