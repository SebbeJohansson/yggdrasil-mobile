package io.github.sebbejohansson.yggdrasil.nodes

import io.github.sebbejohansson.yggdrasil.core.UsageRow
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/**
 * Claude and Copilot usage, as a machine's Sindri keeps it (GET /v1/usage):
 * every agent turn, every answer its Norn asked for, and every call a paired
 * device reported (this phone's Claude bridge, POST /v1/usage). The goal
 * dialog shows one goal's, the Ask tab one chat's, Settings → Machines each
 * machine's Claude window and Copilot month.
 */
data class UsageTotal(
    val key: String,
    val calls: Int = 0,
    /** All the input, the cache's reads and writes included. */
    val tokensIn: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
    val tokensOut: Long = 0,
    val reasoning: Long = 0,
    /** Claude's API-equivalent cost. */
    val costUsd: Double = 0.0,
    /** Copilot's AI credits. */
    val credits: Double = 0.0,
)

/** Claude's plan window: tokens in the last [hours] against the budget; [budget] null when none is set. */
data class UsageWindow(val hours: Double, val tokens: Long, val budget: Long?, val share: Double)

/** Copilot's AI credits this calendar month ([month] like 2026-11); [budget] null when none is set. */
data class CopilotMonth(val month: String, val credits: Double, val tokens: Long, val budget: Double?, val share: Double)

data class UsageReport(
    val total: UsageTotal = UsageTotal("total"),
    val byDay: List<UsageTotal> = emptyList(),
    val byGoal: List<UsageTotal> = emptyList(),
    /** "agent", "norn" or "norn:<feature>", "device:<name>". */
    val byCaller: List<UsageTotal> = emptyList(),
    /** claude or copilot. */
    val byEngine: List<UsageTotal> = emptyList(),
    val byModel: List<UsageTotal> = emptyList(),
    /** "development" and "checks" (what verifying the goal used); empty from a Sindri without the split. */
    val byPurpose: List<UsageTotal> = emptyList(),
    /** Keyed by Sindri's agent id. */
    val byAgent: List<UsageTotal> = emptyList(),
    /** Null from the phone's own table, which has no window. */
    val window: UsageWindow? = null,
    val copilot: CopilotMonth? = null,
) {
    fun engine(name: String): UsageTotal? = byEngine.firstOrNull { it.key == name }?.takeIf { it.calls > 0 }
}

object Usage {
    /** The most entries one POST /v1/usage takes (Sindri's MaxUsageReport). */
    const val MAX_BATCH = 500

    /** Sindri's answer, tolerant of anything missing (an older Sindri leaves out what it had not yet). */
    fun parse(json: String): UsageReport {
        val o = JSONObject(json)
        return UsageReport(
            total = o.optJSONObject("total")?.let(::total)?.copy(key = "total") ?: UsageTotal("total"),
            byDay = list(o, "byDay"),
            byGoal = list(o, "byGoal"),
            byCaller = list(o, "byCaller"),
            byEngine = list(o, "byEngine"),
            byModel = list(o, "byModel"),
            byPurpose = list(o, "byPurpose"),
            byAgent = list(o, "byAgent").filter { it.key.isNotEmpty() },
            window = o.optJSONObject("window")?.let { w ->
                UsageWindow(w.optDouble("hours", 5.0).orZero(), w.optLong("tokens"), w.optLong("budget").takeIf { it > 0 }, w.optDouble("share", 0.0).orZero())
            },
            copilot = o.optJSONObject("copilot")?.let { c ->
                CopilotMonth(c.optString("month"), c.optDouble("credits", 0.0).orZero(), c.optLong("tokens"),
                    c.optDouble("budget", 0.0).orZero().takeIf { it > 0 }, c.optDouble("share", 0.0).orZero())
            },
        )
    }

    private fun Double.orZero() = if (isNaN() || isInfinite()) 0.0 else this

    private fun list(o: JSONObject, k: String): List<UsageTotal> {
        val a = o.optJSONArray(k) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::total) }
    }

    private fun total(t: JSONObject) = UsageTotal(
        key = t.optString("key"),
        calls = t.optInt("calls"),
        tokensIn = t.optLong("tokensIn"),
        cacheRead = t.optLong("cacheRead"),
        cacheWrite = t.optLong("cacheWrite"),
        tokensOut = t.optLong("tokensOut"),
        reasoning = t.optLong("reasoning"),
        costUsd = t.optDouble("costUsd", 0.0).orZero(),
        credits = t.optDouble("credits", 0.0).orZero(),
    )

    /** The GET's path and query: one goal's or one conversation's, or the last week's. */
    fun path(goal: Long?, session: String?): String {
        val q = listOfNotNull(goal?.let { "goal=$it" }, session?.let { "session=" + java.net.URLEncoder.encode(it, "UTF-8") })
        return "/v1/usage" + if (q.isEmpty()) "" else q.joinToString("&", prefix = "?")
    }

    /** The phone's rows in batches Sindri takes, oldest first. */
    fun batches(rows: List<UsageRow>, max: Int = MAX_BATCH): List<List<UsageRow>> = rows.sortedBy { it.at }.chunked(max.coerceAtLeast(1))

    /** POST /v1/usage's body: this phone's name and its rows, each with its ref. */
    fun postBody(device: String, rows: List<UsageRow>): JSONObject = JSONObject()
        .put("device", device)
        .put("entries", JSONArray(rows.take(MAX_BATCH).map { r ->
            JSONObject()
                .put("ref", r.ref)
                .put("engine", r.engine)
                .put("at", r.at)
                .put("tokensIn", r.tokensIn)
                .put("cacheRead", r.cacheRead)
                .put("cacheWrite", r.cacheWrite)
                .put("tokensOut", r.tokensOut)
                .put("costUsd", r.costUsd)
                .apply {
                    if (r.model.isNotEmpty()) put("model", r.model)
                    if (r.session.isNotEmpty()) put("session", r.session)
                    if (r.feature.isNotEmpty()) put("feature", r.feature)
                }
        }))

    /**
     * A Sindri from before the route answers 404 (no such path) or 405 (the
     * path is there, for GET only): not an error, the rows wait for a newer one.
     */
    fun unsupported(message: String?): Boolean = message != null && ("answered 404" in message || "answered 405" in message)

    /** The phone's own rows as a report, for a chat this phone answered: no window, Claude only. */
    fun local(rows: List<UsageRow>, zone: ZoneId = ZoneId.systemDefault()): UsageReport {
        fun sum(key: String, of: List<UsageRow>) = UsageTotal(
            key = key, calls = of.size,
            tokensIn = of.sumOf { it.tokensIn }, cacheRead = of.sumOf { it.cacheRead }, cacheWrite = of.sumOf { it.cacheWrite },
            tokensOut = of.sumOf { it.tokensOut }, costUsd = of.sumOf { it.costUsd },
        )
        fun group(key: (UsageRow) -> String) = rows.groupBy(key).map { (k, v) -> sum(k, v) }.sortedByDescending { it.key }
        return UsageReport(
            total = sum("total", rows),
            byDay = group { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate().toString() },
            byCaller = group { if (it.feature.isEmpty()) "phone" else "phone:${it.feature}" },
            byEngine = group { it.engine },
            byModel = group { it.model },
        )
    }

    /** 950, 12.3k, 4.5M. */
    fun count(n: Long): String = when {
        n >= 1_000_000 -> trim("%.1f".format(n / 1_000_000.0)) + "M"
        n >= 1_000 -> trim("%.1f".format(n / 1_000.0)) + "k"
        else -> n.toString()
    }

    private fun trim(s: String) = s.replace(',', '.').removeSuffix(".0")

    fun dollars(usd: Double): String = if (usd > 0 && usd < 0.01) "<$0.01" else "$" + "%.2f".format(usd).replace(',', '.')

    fun credits(c: Double): String = trim("%.1f".format(c))

    /** "12 calls · 45.2k in · 3.1k out · $0.42 · 3 credits": what a total holds, leaving out what is nothing. */
    fun line(t: UsageTotal): String = listOfNotNull(
        "${t.calls} call${if (t.calls == 1) "" else "s"}",
        "${count(t.tokensIn)} in",
        "${count(t.tokensOut)} out",
        t.costUsd.takeIf { it > 0 }?.let(::dollars),
        t.credits.takeIf { it > 0 }?.let { "${credits(it)} credits" },
    ).joinToString(" · ")

    /** "1.2M read · 40k written", or null without cache use. */
    fun cacheLine(t: UsageTotal): String? = if (t.cacheRead + t.cacheWrite == 0L) null
    else "cache: ${count(t.cacheRead)} read · ${count(t.cacheWrite)} written"

    /** A byPurpose key in words: development → Developing, checks → Checks. */
    fun purposeLabel(key: String): String = when (key) {
        "development" -> "Developing the goal"
        "checks" -> "Checks"
        else -> key.replaceFirstChar { it.uppercase() }
    }

    /** A byCaller key in words: agent → agents, norn:chat → Norn: chat, device:phone → phone. */
    fun callerLabel(key: String): String = when {
        key == "agent" -> "agents"
        key.startsWith("device:") -> key.removePrefix("device:").ifEmpty { "a device" }
        key.contains(':') -> key.substringBefore(':').replaceFirstChar { it.uppercase() } + ": " + key.substringAfter(':')
        key.isEmpty() -> "other"
        else -> key.replaceFirstChar { it.uppercase() }
    }

    /** "Claude 42% of 5h window": the share when a budget is set, else the tokens. */
    fun windowLine(w: UsageWindow): String {
        val hours = trim("%.1f".format(w.hours))
        return if (w.budget != null) "Claude ${Math.round(w.share * 100)}% of ${hours}h window"
        else "Claude ${count(w.tokens)} tokens in ${hours}h"
    }

    /** "Copilot 31 of 100 credits (Nov)", or its credits alone without a budget. */
    fun copilotLine(c: CopilotMonth): String {
        val month = monthName(c.month)?.let { " ($it)" } ?: ""
        return if (c.budget != null) "Copilot ${credits(c.credits)} of ${credits(c.budget)} credits$month"
        else "Copilot ${credits(c.credits)} credits$month"
    }

    /** A machine's meter, for Settings → Machines. */
    fun meter(r: UsageReport): String = listOfNotNull(r.window?.let(::windowLine), r.copilot?.let(::copilotLine)).joinToString(" · ")

    /** Over 80% of a budget: the meter warns (Sindri raises claude-usage there). */
    fun high(r: UsageReport): Boolean = (r.window?.takeIf { it.budget != null }?.share ?: 0.0) >= 0.8 ||
        (r.copilot?.takeIf { it.budget != null }?.share ?: 0.0) >= 0.8

    private fun monthName(month: String): String? = runCatching {
        java.time.YearMonth.parse(month).month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)
    }.getOrNull()

    /** The chat's line: "Claude · 3 calls · 12k in · 2k out · $0.05", or null when nothing was used. */
    fun chatLine(r: UsageReport): String? {
        if (r.total.calls == 0) return null
        val engines = r.byEngine.filter { it.calls > 0 }.joinToString(" + ") { it.key.replaceFirstChar { c -> c.uppercase() } }
        return listOf(engines.ifEmpty { "Used" }, line(r.total)).joinToString(" · ")
    }
}
