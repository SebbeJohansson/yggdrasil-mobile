package io.github.sebbejohansson.yggdrasil.core

/**
 * One call this phone made to Claude itself (the bridge's `claude -p`), for
 * the usage table: what it used, what it was for, and whether a paired
 * machine's Sindri has it yet. Sindri counts the phone's calls in its Claude
 * window only once they are sent (nodes/MachineService.kt, POST /v1/usage).
 */
data class UsageRow(
    /** This phone's own id for it: Sindri counts a ref sent twice once. */
    val ref: String,
    /** Epoch ms. */
    val at: Long,
    /** claude or copilot; the phone only calls Claude. */
    val engine: String = "claude",
    val model: String = "",
    /** The Ask chat it was for (`phone-<conversation id>`, as a machine's Norn knows it); empty for anything else. */
    val session: String = "",
    /** What asked: the request's purpose (chat, jobs, huginn…). */
    val feature: String = "",
    /** All the input, the cache's reads and writes included. */
    val tokensIn: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
    val tokensOut: Long = 0,
    val costUsd: Double = 0.0,
    val sent: Boolean = false,
)

interface UsageStore {
    fun add(row: UsageRow)

    /** The oldest rows not sent yet, at most [limit]. */
    fun unsent(limit: Int): List<UsageRow>

    fun markSent(refs: Collection<String>)

    /** One Ask chat's rows, oldest first. */
    fun forSession(session: String): List<UsageRow>

    /** Forgets sent rows older than [at] (epoch ms): Sindri keeps them from then on. */
    fun deleteSentBefore(at: Long)
}

class InMemoryUsageStore : UsageStore {
    private val rows = mutableListOf<UsageRow>()
    @Synchronized override fun add(row: UsageRow) {
        if (rows.none { it.ref == row.ref }) rows += row
    }
    @Synchronized override fun unsent(limit: Int) = rows.filter { !it.sent }.sortedBy { it.at }.take(limit)
    @Synchronized override fun markSent(refs: Collection<String>) {
        val set = refs.toSet()
        for (i in rows.indices) if (rows[i].ref in set) rows[i] = rows[i].copy(sent = true)
    }
    @Synchronized override fun forSession(session: String) = rows.filter { it.session == session }.sortedBy { it.at }
    @Synchronized override fun deleteSentBefore(at: Long) { rows.removeAll { it.sent && it.at < at } }
}
