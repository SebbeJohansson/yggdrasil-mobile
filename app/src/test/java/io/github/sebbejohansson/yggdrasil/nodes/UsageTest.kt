package io.github.sebbejohansson.yggdrasil.nodes

import android.app.Application
import io.github.sebbejohansson.yggdrasil.core.InMemoryUsageStore
import io.github.sebbejohansson.yggdrasil.core.UsageRow
import io.github.sebbejohansson.yggdrasil.update.TokenVault
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UsageTest {
    private val vps = Machine("vps", "VPS", "vps.tail1234.ts.net")

    @Test
    fun `reads Sindri's usage, totals, lists, window and Copilot's month`() {
        val r = Usage.parse("""{"since":0,"goalId":7,
            "total":{"key":"total","calls":5,"tokensIn":12000,"cacheRead":9000,"cacheWrite":1000,"tokensOut":800,"reasoning":40,"costUsd":0.42,"credits":3.5},
            "byDay":[{"key":"2026-11-29","calls":5,"tokensIn":12000,"tokensOut":800}],
            "byGoal":[{"key":"7","calls":5}],
            "byCaller":[{"key":"agent","calls":4},{"key":"device:phone","calls":1}],
            "byEngine":[{"key":"copilot","calls":2,"credits":3.5},{"key":"claude","calls":3,"costUsd":0.42}],
            "byModel":[{"key":"","calls":1},{"key":"some-model","calls":4}],
            "byAgent":[{"key":"a-1","calls":3},{"key":"","calls":2}],
            "recent":[{"at":1,"source":"agent","engine":"claude","tokensIn":1,"tokensOut":1}],
            "window":{"hours":5,"tokens":420,"budget":1000,"share":0.42},
            "copilot":{"month":"2026-11","credits":31,"tokens":9000,"budget":100,"share":0.31}}""")
        assertEquals(5, r.total.calls)
        assertEquals(12000L, r.total.tokensIn)
        assertEquals(9000L, r.total.cacheRead)
        assertEquals(1000L, r.total.cacheWrite)
        assertEquals(40L, r.total.reasoning)
        assertEquals(3.5, r.total.credits, 1e-9)
        assertEquals(listOf("agent", "device:phone"), r.byCaller.map { it.key })
        assertEquals(3, r.engine("claude")?.calls)
        assertNull(r.engine("nothing"))
        // An agent with no id is not an agent.
        assertEquals(listOf("a-1"), r.byAgent.map { it.key })
        assertEquals(UsageWindow(5.0, 420, 1000, 0.42), r.window)
        assertEquals(CopilotMonth("2026-11", 31.0, 9000, 100.0, 0.31), r.copilot)
        assertEquals("Claude 42% of 5h window · Copilot 31 of 100 credits (Nov)", Usage.meter(r))
        assertFalse(Usage.high(r))
    }

    @Test
    fun `reads the split between developing a goal and checking it`() {
        val r = Usage.parse("""{"total":{"calls":3},"byPurpose":[{"key":"development","calls":2,"tokensIn":900},{"key":"checks","calls":1,"tokensIn":100}]}""")
        assertEquals(listOf("development", "checks"), r.byPurpose.map { it.key })
        assertEquals(100L, r.byPurpose[1].tokensIn)
        assertEquals("Developing the goal", Usage.purposeLabel("development"))
        assertEquals("Checks", Usage.purposeLabel("checks"))
        assertTrue(Usage.parse("""{"total":{"calls":1}}""").byPurpose.isEmpty())
    }

    @Test
    fun `an older Sindri's answer, missing most of it, still reads`() {
        val r = Usage.parse("""{"total":{"key":"total","calls":2,"tokensIn":100,"tokensOut":10,"costUsd":0.01},"window":{"hours":5,"tokens":110,"share":0}}""")
        assertEquals(2, r.total.calls)
        assertEquals(0L, r.total.cacheRead)
        assertEquals(0.0, r.total.credits, 0.0)
        assertTrue(r.byEngine.isEmpty())
        assertNull(r.copilot)
        // No budget: tokens instead of a share.
        assertNull(r.window?.budget)
        assertEquals("Claude 110 tokens in 5h", Usage.meter(r))
        assertEquals(UsageReport(), Usage.parse("{}").copy(window = null))
        assertEquals("Copilot 2.5 credits (Nov)", Usage.copilotLine(CopilotMonth("2026-11", 2.5, 0, null, 0.0)))
        assertTrue(Usage.high(Usage.parse("""{"window":{"hours":5,"tokens":900,"budget":1000,"share":0.9}}""")))
    }

    @Test
    fun `says a total in words`() {
        assertEquals("950", Usage.count(950))
        assertEquals("12.3k", Usage.count(12_345))
        assertEquals("1k", Usage.count(1_000))
        assertEquals("4.5M", Usage.count(4_500_000))
        val t = UsageTotal("total", calls = 3, tokensIn = 12_000, cacheRead = 9_000, cacheWrite = 1_000, tokensOut = 2_000, costUsd = 0.05)
        assertEquals("3 calls · 12k in · 2k out · $0.05", Usage.line(t))
        assertEquals("cache: 9k read · 1k written", Usage.cacheLine(t))
        assertNull(Usage.cacheLine(t.copy(cacheRead = 0, cacheWrite = 0)))
        assertEquals("1 call · 0 in · 0 out · 2 credits", Usage.line(UsageTotal("x", calls = 1, credits = 2.0)))
        assertEquals("agents", Usage.callerLabel("agent"))
        assertEquals("Norn: chat", Usage.callerLabel("norn:chat"))
        assertEquals("phone", Usage.callerLabel("device:phone"))
        assertEquals("/v1/usage?goal=7", Usage.path(7, null))
        assertEquals("/v1/usage?session=phone-3", Usage.path(null, "phone-3"))
        assertEquals("/v1/usage", Usage.path(null, null))
    }

    @Test
    fun `the phone's own rows make a chat's report`() {
        val rows = listOf(
            UsageRow("a", at = 1_000, model = "m1", session = "phone-1", feature = "chat", tokensIn = 100, cacheRead = 60, tokensOut = 10, costUsd = 0.01),
            UsageRow("b", at = 2_000, model = "m1", session = "phone-1", feature = "chat", tokensIn = 200, tokensOut = 20, costUsd = 0.02),
        )
        val r = Usage.local(rows, ZoneOffset.UTC)
        assertEquals(2, r.total.calls)
        assertEquals(300L, r.total.tokensIn)
        assertEquals(0.03, r.total.costUsd, 1e-9)
        assertEquals(listOf("claude"), r.byEngine.map { it.key })
        assertEquals(listOf("phone:chat"), r.byCaller.map { it.key })
        assertEquals(listOf("1970-01-01"), r.byDay.map { it.key })
        assertNull(r.window)
        assertEquals("Claude · 2 calls · 300 in · 30 out · $0.03", Usage.chatLine(r))
        assertNull(Usage.chatLine(Usage.local(emptyList())))
    }

    @Test
    fun `builds Sindri's body with each row's ref, in batches of at most 500`() {
        val row = UsageRow("ref-1", at = 5, model = "m", session = "phone-2", feature = "chat", tokensIn = 1200, cacheRead = 1000, cacheWrite = 100, tokensOut = 50, costUsd = 0.5)
        val body = Usage.postBody("phone", listOf(row, row.copy(ref = "ref-2", model = "", session = "", feature = "")))
        assertEquals("phone", body.getString("device"))
        val entries = body.getJSONArray("entries")
        assertEquals(2, entries.length())
        val e = entries.getJSONObject(0)
        assertEquals("ref-1", e.getString("ref"))
        assertEquals("claude", e.getString("engine"))
        assertEquals(5L, e.getLong("at"))
        assertEquals(1200L, e.getLong("tokensIn"))
        assertEquals(1000L, e.getLong("cacheRead"))
        assertEquals(100L, e.getLong("cacheWrite"))
        assertEquals(50L, e.getLong("tokensOut"))
        assertEquals(0.5, e.getDouble("costUsd"), 1e-9)
        assertEquals("phone-2", e.getString("session"))
        assertEquals("chat", e.getString("feature"))
        // Nothing said is left out rather than sent empty.
        assertFalse(entries.getJSONObject(1).has("model"))
        assertFalse(entries.getJSONObject(1).has("session"))

        val many = (1..1201).map { UsageRow("r$it", at = (1201 - it).toLong()) }
        val batches = Usage.batches(many)
        assertEquals(listOf(500, 500, 201), batches.map { it.size })
        assertEquals("r1201", batches.first().first().ref) // oldest first
        assertEquals(500, Usage.postBody("phone", many).getJSONArray("entries").length())
        assertTrue(Usage.unsupported("VPS's sindri answered 404: not found"))
        assertTrue(Usage.unsupported("VPS's sindri answered 405"))
        assertFalse(Usage.unsupported("VPS's sindri answered 503: the usage ledger is off"))
    }

    private class MemoryVault : TokenVault {
        var value: String? = null
        override fun get() = value
        override fun set(token: String?) { value = token }
    }

    private class FakeClient(machine: Machine, private val work: Boolean, private val refuse: String?) : MachineClient(machine, "t") {
        val posts = mutableListOf<JSONObject>()
        val calls = mutableListOf<String>()
        override fun call(part: String, method: String, path: String, body: JSONObject?, timeoutMs: Int): String {
            calls += "$method $path"
            return when {
                path == "/health" -> """{"version":"v0.4.0"${if (work) ""","work":true""" else ""}}"""
                path == "/v1/usage" && method == "POST" -> {
                    refuse?.let { throw IOException("VPS's sindri answered $it") }
                    posts += body!!
                    """{"received":${body.getJSONArray("entries").length()}}"""
                }
                path == "/v1/sessions" -> """{"claude":{"sessions":[]}}"""
                else -> "{}"
            }
        }
    }

    private fun service(store: InMemoryUsageStore, clients: MutableList<FakeClient>, work: Boolean = false, refuse: String? = null): MachineService {
        val vaults = mutableMapOf<String, MemoryVault>()
        val settings = MachineSettings(RuntimeEnvironment.getApplication()) { id -> vaults.getOrPut(id) { MemoryVault() } }
        settings.save(vps, "t")
        return MachineService(settings, me = { "phone" }, clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), io = kotlinx.coroutines.Dispatchers.Unconfined,
            clientFor = { m, _ -> FakeClient(m, work, refuse).also { clients += it } }, usage = { store })
    }

    @Test
    fun `sends the phone's calls to the machine in batches and marks them sent`() = runTest {
        val store = InMemoryUsageStore()
        (1..1201).forEach { store.add(UsageRow("r$it", at = it.toLong(), tokensIn = 10)) }
        val clients = mutableListOf<FakeClient>()
        val machines = service(store, clients)
        machines.refresh()
        val posts = clients.flatMap { it.posts }
        assertEquals(listOf(500, 500, 201), posts.map { it.getJSONArray("entries").length() })
        assertTrue(posts.all { it.getString("device") == "phone" })
        assertTrue(store.unsent(10).isEmpty())
        // Nothing left: nothing more is sent, and the background round asks no machine at all.
        clients.clear()
        machines.reportUsage()
        assertTrue(clients.isEmpty())
    }

    @Test
    fun `the background round sends what waits`() = runTest {
        val store = InMemoryUsageStore()
        store.add(UsageRow("r1", at = 1, tokensIn = 10))
        val clients = mutableListOf<FakeClient>()
        service(store, clients).reportUsage()
        assertEquals(1, clients.flatMap { it.posts }.size)
        assertTrue(store.unsent(10).isEmpty())
    }

    @Test
    fun `an older Sindri keeps them queued and is not asked again for a while`() = runTest {
        val store = InMemoryUsageStore()
        store.add(UsageRow("r1", at = 1, tokensIn = 10))
        val clients = mutableListOf<FakeClient>()
        val machines = service(store, clients, refuse = "404: not found")
        machines.refresh()
        assertEquals(1, store.unsent(10).size)
        assertEquals(1, clients.flatMap { it.calls }.count { it == "POST /v1/usage" })
        machines.refresh()
        assertEquals(1, clients.flatMap { it.calls }.count { it == "POST /v1/usage" })
        // Offline or failing otherwise: tried again at the next read.
        val other = mutableListOf<FakeClient>()
        val down = service(store, other, refuse = "503: the usage ledger is off")
        down.refresh()
        down.refresh()
        assertEquals(2, other.flatMap { it.calls }.count { it == "POST /v1/usage" })
        assertEquals(1, store.unsent(10).size)
    }

    @Test
    fun `never sends to a work machine`() = runTest {
        val store = InMemoryUsageStore()
        store.add(UsageRow("r1", at = 1, tokensIn = 10))
        val clients = mutableListOf<FakeClient>()
        val machines = service(store, clients, work = true)
        machines.refresh()
        machines.reportUsage()
        assertTrue(clients.flatMap { it.calls }.none { "/v1/usage" in it })
        assertEquals(1, store.unsent(10).size)
    }

    @Test
    fun `reads a goal's and a chat's usage from Sindri`() {
        val c = object : MachineClient(vps, "t") {
            val paths = mutableListOf<String>()
            override fun call(part: String, method: String, path: String, body: JSONObject?, timeoutMs: Int): String {
                paths += "$part $method $path"
                return """{"total":{"key":"total","calls":1}}"""
            }
        }
        assertEquals(1, c.usage(goal = 7).total.calls)
        c.usage(session = "phone-3")
        assertEquals(listOf("sindri GET /v1/usage?goal=7", "sindri GET /v1/usage?session=phone-3"), c.paths)
    }

    @Test
    fun `reads a Copilot agent's credits`() {
        assertEquals(2.5, GoalWork.parseAgent("""{"id":"a","status":"done","copilotCredits":2.5}""").copilotCredits!!, 1e-9)
        assertNull(GoalWork.parseAgent("""{"id":"a","status":"done"}""").copilotCredits)
    }
}
