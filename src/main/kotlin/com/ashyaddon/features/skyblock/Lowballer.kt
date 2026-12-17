package com.ashyaddon.features.skyblock

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.Coins
import com.ashyaddon.utils.ScoreboardUtils
import com.ashyaddon.utils.ashyMessage
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.ActionSetting
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import java.io.File
import java.util.Locale
import kotlin.random.Random
import com.mojang.blaze3d.Blaze3D

object Lowballer : Module(
    name = "(A) Lowballer",
    category = Category.SKYBLOCK,
    description = "Advertises your purse in chat on a timer and replies to people who visit you."
) {
    private val autoDecide by BooleanSetting("Auto Decide", true, desc = "Fills in your ads by itself: your own name to /visit, and your purse plus bank as what you're lowballing with.")
    private val visitName by StringSetting("Visit name", "", 16, desc = "The name your ads tell people to /visit. Empty uses your own.", placeholder = "").withDependency { !autoDecide }
    private val purse by StringSetting("Purse", "", 16, desc = "What your ads say you're lowballing with. Empty uses the purse on your scoreboard. A plain number is read as billions.", placeholder = "").withDependency { !autoDecide }
    private val minDelay by NumberSetting("Min delay", 40, 5..300, 1, desc = "The shortest wait between two ads.", unit = "s")
    private val maxDelay by NumberSetting("Max delay", 60, 5..300, 1, desc = "The longest wait between two ads. Each wait is a random time between the two.", unit = "s")
    private val onlyHub by BooleanSetting("Only in Hub", true, desc = "Holds your ads while you're anywhere but the Hub.")
    private val variations by BooleanSetting("Vary messages", true, desc = "Sometimes adds one of your extra words or changes the ending.")
    private val breakEvery by NumberSetting("Break every", 0, 0..50, 1, desc = "Takes a break after this many ads. 0 never does.")
    private val breakFor by NumberSetting("Break length", 120, 10..900, 10, desc = "How long each break lasts.", unit = "s")
    private val replies by BooleanSetting("Reply to visitors", true, desc = "Messages each player who visits your island one of your replies a few seconds after they arrive.")
    private val editor by ActionSetting("Messages", desc = "Opens the messages file: your ads, replies to visitors, and the words and endings used to vary them. Changes load on their own.") {
        Messages.reload()
        Blaze3D.openUri(Messages.file.toURI())
    }
    private val preview by ActionSetting("Preview", desc = "Writes your next three ads in chat without sending them.") { preview() }
    private val visitorList by ActionSetting("Visitors", desc = "Lists who visited your island in the last hour.") { showVisitors() }

    private class Planned(val index: Int, val word: String?, val ending: String?)
    private class Visit(val name: String, val at: Long)

    private const val CHAT_LIMIT = 256
    private const val REPLY_AGAIN_MS = 600_000L
    private const val HOUR_MS = 3_600_000L
    private const val TOO_ALIKE = 0.6
    private const val REFUSED_REPEAT = "You cannot say the same message twice!"
    private val ISLAND_VISITOR = Regex("^\\[SkyBlock] (?:\\[[^]]+] )?(\\w{1,16}) is visiting Your Island!$")
    private val TAB_BANK = Regex("^Bank: ([^/]+?)(?: / (.+))?$")

    private val upcoming = ArrayList<Planned>()
    private var upcomingVersion = -1
    private val recent = ArrayDeque<String>()
    private var lastReply = -1
    private var lastSentAt = 0L
    private var nextAt = 0L
    private var paused = false
    private var refused = false
    private var waitingForPurse = false
    private var sinceBreak = 0
    private var startedAt = 0L
    private var adsSent = 0
    private var visitors = 0
    private var repliesSent = 0
    private val visits = ArrayDeque<Visit>()
    private val repliedAt = HashMap<String, Long>()
    private val pendingReplies = ArrayList<Visit>()
    private var readAt = 0L
    private var purseCoins = Double.NaN
    private var tabBank = Double.NaN
    @Volatile private var siteBank = Double.NaN
    @Volatile private var siteAsking = false
    private var siteAskedAt = 0L

    init {
        on<TickStartEvent> {
            if (refused) return@on toggle()
            val connection = mc.connection ?: return@on
            if (mc.player == null) return@on
            val now = System.currentTimeMillis()
            sendDueReplies(now)
            if (onlyHub && !LocationUtils.isCurrentArea(Island.Hub)) {
                if (!paused) ashyMessage("Lowballer paused until you're back in the Hub.")
                paused = true
                nextAt = maxOf(nextAt, now + 3000)
                return@on
            }
            paused = false
            if (now < nextAt) return@on
            if (breakEvery > 0 && sinceBreak >= breakEvery) {
                sinceBreak = 0
                nextAt = now + breakFor * 1000L
                return@on
            }
            Messages.reloadIfChanged()
            if (purseUnknown()) {
                if (!waitingForPurse) ashyMessage("Lowballer is waiting for your purse to show on the scoreboard. Turn off Auto Decide and type an amount into Purse to use that instead.")
                waitingForPurse = true
                nextAt = now + 5000
                return@on
            }
            waitingForPurse = false
            val ad = takeNext() ?: return@on
            connection.sendChat(ad)
            remember(ad)
            lastSentAt = now
            adsSent++
            sinceBreak++
            nextAt = now + delayMs()
        }

        on<MessageEvent.Chat> {
            if (refused || !enabled) return@on
            val line = message.noControlCodes.trim()
            val now = System.currentTimeMillis()
            if (line == REFUSED_REPEAT && now - lastSentAt < 5000) {
                adsSent = (adsSent - 1).coerceAtLeast(0)
                nextAt = now + Random.nextLong(1000, 3000)
            } else ISLAND_VISITOR.matchEntire(line)?.let { visited(it.groupValues[1], now) }
        }
    }

    override fun onEnable() {
        super.onEnable()
        Messages.reloadIfChanged()
        refused = Messages.get(Kind.ADS).isEmpty()
        if (refused) return ashyMessage("Lowballer has no ads to send. Add some to the messages file, then turn it on again.")
        startedAt = System.currentTimeMillis()
        adsSent = 0
        visitors = 0
        repliesSent = 0
        sinceBreak = 0
        paused = false
        waitingForPurse = false
        pendingReplies.clear()
        nextAt = startedAt + Random.nextLong(2000, 5000)
        ashyMessage("Lowballer on: an ad every ${delayText()}${if (onlyHub) ", in the Hub." else "."}")
    }

    override fun onDisable() {
        pendingReplies.clear()
        if (!refused) {
            val minutes = maxOf(1L, (System.currentTimeMillis() - startedAt) / 60_000L)
            ashyMessage("Lowballer off: $adsSent ads, $visitors visitors, $repliesSent replies in $minutes min.")
        }
        super.onDisable()
    }

    private fun visited(name: String, now: Long) {
        visitors++
        visits.addLast(Visit(name, now))
        while (visits.isNotEmpty() && now - visits.first().at > HOUR_MS) visits.removeFirst()
        if (!replies || Messages.get(Kind.REPLIES).isEmpty()) return
        val key = name.lowercase(Locale.ROOT)
        val last = repliedAt[key]
        if (last != null && now - last < REPLY_AGAIN_MS) return
        repliedAt[key] = now
        pendingReplies.add(Visit(name, now + Random.nextLong(1000, 4000)))
    }

    private fun sendDueReplies(now: Long) {
        val connection = mc.connection ?: return
        val due = pendingReplies.filter { it.at <= now }
        pendingReplies.removeAll(due)
        for (visit in due) {
            val reply = reply(visit.name) ?: continue
            connection.sendCommand("msg ${visit.name} $reply")
            repliesSent++
        }
    }

    private fun reply(visitor: String): String? {
        val lines = Messages.get(Kind.REPLIES)
        if (lines.isEmpty()) return null
        var pick = Random.nextInt(lines.size)
        if (pick == lastReply && lines.size > 1) pick = (pick + 1) % lines.size
        lastReply = pick
        return fill(lines[pick]).replace("{visitor}", visitor).take(251 - visitor.length)
    }

    private fun takeNext(): String? {
        val at = pick(recent, emptySet())
        return if (at < 0) null else render(upcoming.removeAt(at))
    }

    private fun preview() {
        Messages.reloadIfChanged()
        val seen = ArrayDeque(recent)
        val taken = HashSet<Int>()
        val out = ArrayList<String>()
        repeat(3) {
            val at = pick(seen, taken)
            if (at < 0) return@repeat
            taken.add(at)
            val line = render(upcoming[at])
            out.add(line)
            seen.addLast(line)
            while (seen.size > 3) seen.removeFirst()
        }
        if (out.isEmpty()) return ashyMessage("You have no ads yet. Add some to the messages file.")
        ashyMessage("Your next ${out.size} ads:")
        out.forEach { ashyMessage(it) }
    }

    // the least like the last three sent, so Hypixel doesn't refuse it as a repeat
    private fun pick(seen: Collection<String>, taken: Set<Int>): Int {
        val ads = Messages.get(Kind.ADS)
        if (ads.isEmpty()) return -1
        if (upcomingVersion != Messages.version) {
            upcoming.clear()
            upcomingVersion = Messages.version
        }
        while (upcoming.size - taken.size < ads.size) planRound(ads.size)
        var best = -1
        var bestScore = Double.MAX_VALUE
        var looked = 0
        for (i in upcoming.indices) {
            if (looked >= ads.size) break
            if (i in taken) continue
            looked++
            val line = render(upcoming[i])
            val score = seen.maxOfOrNull { if (it.equals(line, true)) 2.0 else alike(it, line) } ?: 0.0
            if (score < TOO_ALIKE) return i
            if (score < bestScore) {
                bestScore = score
                best = i
            }
        }
        return best
    }

    private fun planRound(size: Int) {
        val words = Messages.get(Kind.WORDS)
        val endings = Messages.get(Kind.ENDINGS)
        for (index in (0 until size).shuffled()) {
            var word: String? = null
            var ending: String? = null
            if (Random.nextDouble() < 0.4) {
                if (words.isNotEmpty() && Random.nextDouble() < 0.5) word = words.random()
                if (endings.isNotEmpty() && Random.nextDouble() < 0.3) ending = endings.random()
            }
            upcoming.add(Planned(index, word, ending))
        }
    }

    private fun remember(line: String) {
        recent.addLast(line)
        while (recent.size > 3) recent.removeFirst()
    }

    private fun render(planned: Planned): String {
        val ads = Messages.get(Kind.ADS)
        var ad = fill(ads[minOf(planned.index, ads.size - 1)])
        if (variations) {
            var varied = ad
            planned.word?.let { varied = "$ad $it" }
            planned.ending?.let { varied = withEnding(varied, it) }
            if (varied.length <= CHAT_LIMIT) ad = varied
        }
        return ad.take(CHAT_LIMIT)
    }

    private fun withEnding(line: String, ending: String): String {
        val base = line.replaceFirst(Regex("[!.]*$"), "")
        return if (ending.isNotEmpty() && ending[0] in "!.?") base + ending else "$base $ending"
    }

    private fun fill(raw: String) = raw.replace("{username}", visitTarget()).replace("#b", purseText())

    private fun visitTarget(): String {
        val name = if (autoDecide) "" else visitName.trim()
        return name.ifEmpty { mc.user.name }
    }

    private fun purseText(): String {
        if (!autoDecide) {
            val typed = purse.trim()
            if (typed.isNotEmpty()) return if (typed.matches(Regex("\\d+(?:\\.\\d+)?"))) "${typed}b" else typed
        }
        read()
        if (purseCoins.isNaN()) return "?"
        return Coins.format(if (autoDecide) purseCoins + bankCoins() else purseCoins).lowercase(Locale.ROOT)
    }

    private fun read() {
        val now = System.currentTimeMillis()
        if (now - readAt < 1000) return
        readAt = now
        purseCoins = ScoreboardUtils.purse()
        if (autoDecide) tabBank = tabBank()
    }

    private fun tabBank(): Double {
        val connection = mc.connection ?: return Double.NaN
        for (info in connection.onlinePlayers) {
            val line = info.tabListDisplayName?.string?.noControlCodes?.trim() ?: continue
            val bank = TAB_BANK.matchEntire(line) ?: continue
            return Coins.amountOf(bank.groupValues[1]) + (bank.groups[2]?.value?.let(Coins::amountOf) ?: 0.0)
        }
        return Double.NaN
    }

    // tab only shows the bank with the widget on, SkyCrypt fills in otherwise
    private fun bankCoins(): Double {
        if (!tabBank.isNaN()) return tabBank
        val now = System.currentTimeMillis()
        if (!siteAsking && now - siteAskedAt > 300_000L) {
            siteAsking = true
            siteAskedAt = now
            val own = mc.user.name
            LowballLookup.pool.execute {
                val liquid = LowballLookup.fetch(own, 0.0)
                if (liquid.problem == null) siteBank = liquid.bank
                siteAsking = false
            }
        }
        return if (siteBank.isNaN()) 0.0 else siteBank
    }

    private fun purseUnknown() = purseText() == "?" && Messages.get(Kind.ADS).any { "#b" in it }

    private fun delayMs(): Long {
        val low = minOf(minDelay, maxDelay)
        val high = maxOf(minDelay, maxDelay)
        return ((low + Random.nextDouble() * (high - low)) * 1000).toLong()
    }

    private fun delayText(): String {
        val low = minOf(minDelay, maxDelay)
        val high = maxOf(minDelay, maxDelay)
        return if (low == high) "$low s" else "$low–$high s"
    }

    private fun showVisitors() {
        val now = System.currentTimeMillis()
        while (visits.isNotEmpty() && now - visits.first().at > HOUR_MS) visits.removeFirst()
        if (visits.isEmpty()) return ashyMessage("No visitors in the last hour.")
        ashyMessage("${visits.size} visitors in the last hour: " + visits.joinToString { "${it.name} (${(now - it.at) / 60_000}m ago)" })
    }

    private fun alike(a: String, b: String): Double {
        val left = words(a)
        val right = words(b)
        if (left.isEmpty() && right.isEmpty()) return 1.0
        return (left intersect right).size.toDouble() / (left union right).size
    }

    private fun words(line: String) = line.lowercase(Locale.ROOT).split(Regex("[^a-z0-9#{}]+")).filter { it.isNotEmpty() }.toSet()

    private enum class Kind(val key: String) { ADS("messages"), REPLIES("responseMessages"), WORDS("randomWords"), ENDINGS("randomEndings") }

    /** The editable lists, kept in config/ashyaddon/lowballer.json and reread when the file changes. */
    private object Messages {
        val file = File(mc.gameDirectory, "config/ashyaddon/lowballer.json")
        private val lists = Kind.entries.associateWith { ArrayList<String>() }
        private var loadedAt = -1L
        var version = 0
            private set

        fun get(kind: Kind): List<String> = lists.getValue(kind)

        fun reload() {
            loadedAt = -1L
            reloadIfChanged()
        }

        fun reloadIfChanged() {
            if (!file.exists()) {
                Kind.entries.forEach { lists.getValue(it).apply { clear(); addAll(defaults(it)) } }
                version++
                save()
                return
            }
            if (file.lastModified() == loadedAt) return
            loadedAt = file.lastModified()
            val root = runCatching { JsonParser.parseString(file.readText()).asJsonObject }.getOrNull() ?: return
            for (kind in Kind.entries) {
                val read = root.getAsJsonArray(kind.key)?.mapNotNull { it.asString.replace('\r', ' ').replace('\n', ' ').trim().ifEmpty { null } }?.distinct().orEmpty()
                lists.getValue(kind).apply { clear(); addAll(read) }
            }
            version++
        }

        private fun save() {
            val root = JsonObject()
            for (kind in Kind.entries) root.add(kind.key, JsonArray().apply { lists.getValue(kind).forEach(::add) })
            file.parentFile.mkdirs()
            file.writeText(GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root))
            loadedAt = file.lastModified()
        }

        private fun defaults(kind: Kind) = when (kind) {
            Kind.ADS -> listOf(
                "/visit {username} Lowballing #b Purse | 20% on skins/dyes | 10-15% everything else",
                "Lowballing #b | taking most items | /visit {username}",
                "Hi! /visit {username} Lowballing #b purse",
                "LOWBALLING | #b | fast deals | /visit {username}",
                "Need coins fast? I'm lowballing with #b - /visit {username}",
                "/visit {username} buying almost anything, #b to spend",
                "Selling something? I pay instantly, #b purse, /visit {username}",
                "Lowballer online with #b | armor, weapons, pets, books | /visit {username}",
                "Paying out on the spot, #b ready - /visit {username}",
                "/visit {username} for a quick sale | lowballing #b",
                "Skip the AH wait, sell to me | #b | /visit {username}",
                "Fast and fair lowballs | #b | /visit {username}",
                "Online and buying | #b | /visit {username}",
                "Every visitor gets an offer | #b | /visit {username}",
            )
            Kind.REPLIES -> listOf(
                "I'll be right with you!", "On my way!", "Just a sec!", "Be right over!", "Coming your way!", "hey {visitor}, one sec!",
                "be there in a moment", "omw {visitor}", "Thanks for visiting, coming now!", "hi {visitor}! be right there", "heading over now",
            )
            Kind.WORDS -> listOf("pls", "ty", "quick", "now", "online", "fast", "rn", "today", "fast trades", "hmu")
            Kind.ENDINGS -> listOf("!", "!!", ".", "ty", ":)", ":D", "!!!", "ty!")
        }
    }
}
