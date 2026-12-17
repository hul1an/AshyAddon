package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.ScoreboardUtils
import com.ashyaddon.utils.TextSwap
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.PartyUtils
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.world.entity.player.Player
import java.util.concurrent.ThreadLocalRandom

/** Only changes what's drawn on your screen, for screenshots and recordings; nothing sent to the server changes. */
object Privacy : Module(
    name = "(A) Privacy",
    category = Categories.MISC,
    description = "Hides your IGN, your party's names and the server id on screen."
) {
    private val nick by BooleanSetting("Nick Hider", true, desc = "Replaces player names on screen. Handy for screenshots.")
    private val nickname by StringSetting("Nickname", "hidden", 32, desc = "What your own name is replaced with.", placeholder = "hidden").withDependency { nick }
    private val hideOwn by BooleanSetting("Hide Own Name", true, desc = "Also hides your own name.").withDependency { nick }
    private val hideTeammates by BooleanSetting("Hide Teammates", true, desc = "Also hides the names of the people in your party.").withDependency { nick }
    private val scrambleParty by BooleanSetting("Scramble Party", false, desc = "Gives each party member their own random name instead of your nickname.").withDependency { nick && hideTeammates }
    private val partyPrefix by StringSetting("Party Prefix", "", 32, desc = "Put in front of every party member's name. Blank adds nothing.", placeholder = "").withDependency { nick }
    private val fakeDate by StringSetting("Scoreboard Date", "", 32, desc = "Shown instead of the real date on the scoreboard. Blank keeps the real one.", placeholder = "01/01/26")
    private val coins by BooleanSetting("Coin Spoofer", false, desc = "Shows a different amount of coins in the purse on the scoreboard. Only you see it.")
    private val coinAmount by StringSetting("Coins", "", 32, desc = "The purse amount to show. Blank keeps the real one.", placeholder = "1,000,000").withDependency { coins }
    private val bits by BooleanSetting("Bits Spoofer", false, desc = "Shows a different amount of bits on the scoreboard. Only you see it.")
    private val bitAmount by StringSetting("Bits", "", 32, desc = "The bits amount to show. Blank keeps the real one.", placeholder = "10,000").withDependency { bits }
    private val serverId by BooleanSetting("Server ID Hider", true, desc = "Hides the server id from the scoreboard.")
    private val mask by StringSetting("Mask", "", 32, desc = "What the server id is replaced with. Empty blanks it out.", placeholder = "").withDependency { serverId }

    private val SERVER_ID = Regex("(?i)(?<![a-z0-9])(mega|mini|m)\\d{1,5}[a-z]{1,2}(?![a-z0-9])")
    private val DATE = Regex("(?<![0-9/])\\d{1,2}/\\d{1,2}/\\d{2,4}(?![0-9/])")
    private val PURSE = Regex("(?m)^\\s*((?:Purse|Piggy): )([\\d,]+(?:\\.\\d+)?(?: \\([+-]?[\\d,.]+\\))?)")
    private val BITS = Regex("(?m)^\\s*(Bits: )([\\d,]+(?: \\([+-]?[\\d,.]+\\))?)")
    private val PLAIN_AMOUNT = Regex("[\\d,]{1,24}")
    private const val CONSONANTS = "bcdfghjklmnprstvwxz"
    private const val VOWELS = "aeiou"
    private val scrambled = HashMap<String, String>()

    init {
        on<TickStartEvent> { TextSwap.set(collect()) }
    }

    override fun onDisable() {
        TextSwap.set(emptyMap())
        super.onDisable()
    }

    private fun collect(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (nick) collectNicks(out)
        val sidebar = ScoreboardUtils.sidebarText()
        val plain = ScoreboardUtils.plainSidebar()
        if (serverId) SERVER_ID.find(sidebar)?.let { out[it.value] = mask }
        val date = fakeDate.trim()
        if (date.isNotEmpty()) DATE.find(plain)?.takeIf { it.value != date }?.let { out[it.value] = date }
        spoof(out, plain, PURSE, shown(coins, coinAmount))
        spoof(out, plain, BITS, shown(bits, bitAmount))
        return out
    }

    private fun spoof(out: MutableMap<String, String>, plain: String, pattern: Regex, shown: String?) {
        if (shown == null) return
        for (match in pattern.findAll(plain)) {
            val label = match.groupValues[1]
            if (match.groupValues[2] != shown) out[label + match.groupValues[2]] = label + shown
        }
    }

    private fun shown(on: Boolean, amount: String): String? {
        if (!on) return null
        val typed = amount.trim()
        if (typed.isEmpty()) return null
        val digits = typed.replace(",", "")
        return if (PLAIN_AMOUNT.matches(typed) && digits.isNotEmpty() && digits.length <= 18) "%,d".format(digits.toLong()) else typed
    }

    private fun collectNicks(out: MutableMap<String, String>) {
        val self = mc.player ?: return
        val level = mc.level ?: return
        val replacement = nickname.trim()
        if (hideOwn && replacement.isNotEmpty()) {
            for (name in listOf(self.scoreboardName, self.name.string, mc.user.name, self.gameProfile.name)) if (name.isNotEmpty()) out[name] = replacement
        }
        val prefix = partyPrefix
        val scramble = hideTeammates && scrambleParty
        val hide = hideTeammates && (scramble || replacement.isNotEmpty())
        if (!hide && prefix.isEmpty()) return
        val names = LinkedHashSet<String>()
        names += PartyUtils.members
        DungeonUtils.dungeonTeammatesNoSelf.forEach { names += it.name }
        for (player in level.players()) if (player !== self && teammate(self, player)) {
            names += player.scoreboardName
            names += player.name.string
        }
        for (name in names) {
            if (name.isEmpty() || name.equals(self.scoreboardName, true)) continue
            out[name] = prefix + if (!hide) name else if (scramble) scrambled(name) else replacement
        }
    }

    private fun teammate(self: Player, player: Player) = player.isCurrentlyGlowing && self.team != null && self.team == player.team

    private fun scrambled(name: String) = scrambled.getOrPut(name.lowercase()) {
        val random = ThreadLocalRandom.current()
        val built = StringBuilder()
        repeat(2 + random.nextInt(3)) {
            built.append(CONSONANTS[random.nextInt(CONSONANTS.length)])
            built.append(VOWELS[random.nextInt(VOWELS.length)])
        }
        if (random.nextBoolean()) built.append(CONSONANTS[random.nextInt(CONSONANTS.length)])
        built[0] = built[0].uppercaseChar()
        if (random.nextInt(3) == 0) built.append(random.nextInt(100))
        built.toString()
    }
}
