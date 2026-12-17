package com.ashyaddon.features.skyblock

import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.Executors

/** Purse and bank from SkyCrypt's stats page, and whether the bank API is on from soopy.dev. */
internal object LowballLookup {
    enum class BankApi { ON, OFF, UNKNOWN }

    class Liquid(val purse: Double, val bank: Double, val api: BankApi, val profile: String?, val problem: String?, val keep: Boolean, val at: Long) {
        val total get() = purse + bank
        val bankHidden get() = api == BankApi.OFF
    }

    private val FIGURES = Regex("purse:(-?[0-9.]+(?:[eE][-+]?\\d+)?),bank:(-?[0-9.]+(?:[eE][-+]?\\d+)?)")
    private val PROFILE = Regex("profile_cute_name:\"([^\"]*)\"")
    private val UUID = Regex("uuid:\"([0-9a-f]{32})\",profile_id")
    private val TIMEOUT = Duration.ofSeconds(8)
    private val SOOPY_TIMEOUT = Duration.ofSeconds(25)
    private val http = HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL).build()

    val pool = Executors.newFixedThreadPool(3, Thread.ofPlatform().name("ashyaddon-lowball-", 0L).daemon(true).factory())

    fun fetch(name: String, claim: Double): Liquid {
        val now = System.currentTimeMillis()
        try {
            val response = get("https://sky.shiiyu.moe/stats/" + URLEncoder.encode(name, StandardCharsets.UTF_8), "text/html,application/xhtml+xml", TIMEOUT)
            val body = response.body()
            FIGURES.find(body)?.let { figures ->
                val purse = figures.groupValues[1].toDouble()
                val bank = figures.groupValues[2].toDouble()
                // only worth the slow bank API check when the numbers fall short
                val api = UUID.find(body)?.takeIf { purse + bank < claim * 0.95 }?.let { bankApi(it.groupValues[1]) } ?: BankApi.UNKNOWN
                return Liquid(purse, bank, api, PROFILE.find(body)?.groupValues?.get(1) ?: "?", null, true, now)
            }
            if ("no profiles found" in body) return problem("no SkyBlock profile", true, now)
            if ("Failed to resolve player" in body) return problem("unknown player", true, now)
        } catch (_: Exception) {
        }
        return problem("couldn't check", false, now)
    }

    private fun bankApi(uuid: String): BankApi = try {
        val data = JsonParser.parseString(get("https://soopy.dev/api/v2/player_skyblock/$uuid", "application/json", SOOPY_TIMEOUT).body()).asJsonObject.getAsJsonObject("data")
        val current = data.getAsJsonObject("stats").get("currentProfileId").asString
        val stats = data.getAsJsonObject("profiles").getAsJsonObject(current).getAsJsonObject("stats")
        if (stats.has("bank_balance")) BankApi.ON else BankApi.OFF
    } catch (_: Exception) {
        BankApi.UNKNOWN
    }

    private fun get(url: String, accept: String, timeout: Duration): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "Minecraft/26.3").header("Accept", accept).timeout(timeout).GET().build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun problem(why: String, keep: Boolean, now: Long) = Liquid(0.0, 0.0, BankApi.UNKNOWN, null, why, keep, now)
}
