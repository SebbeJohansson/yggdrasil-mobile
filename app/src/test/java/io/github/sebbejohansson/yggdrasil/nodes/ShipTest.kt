package io.github.sebbejohansson.yggdrasil.nodes

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ShipTest {
    private val goals = Goals.parse("""{"goals":[
        {"id":7,"title":"CSV export","repos":["app","api"],"state":"done","next":{"action":"approve","text":"Approve the pull requests to merge them"},
         "tasks":[{"id":1,"repo":"app","agent":"a1","status":"done","branch":"ygg/csv-app"},{"id":2,"repo":"api","agent":"a2","status":"done","branch":"ygg/csv-api"}],
         "ship":{"goalId":7,"state":"awaiting-approval","by":"night","startedAt":100,"updatedAt":200,"note":"green; waiting for an approval",
           "parts":[
             {"repo":"app","agent":"a1","url":"https://github.com/o/app/pull/3","mode":"native","ci":"passing","review":"waiting","rounds":0,
              "nativeState":"watching","nativeVersion":"2.1.340","approvedSha":"abc"},
             {"repo":"api","agent":"a2","url":"https://github.com/o/api/pull/9","mode":"sindri","ci":"failing","review":"changes-requested","conflicts":true,
              "rounds":2,"fixing":true,"nativeState":"stalled"},
             {"repo":"web","agent":"a3","mode":"sindri","rounds":0,"error":"push refused"},
             {"agent":"no repo","mode":"sindri","rounds":0}]}},
        {"id":8,"title":"Done, never shipped","repos":["app"],"state":"done","next":{"action":"review","text":"Review"},"tasks":[]},
        {"id":9,"title":"Still running","repos":["app"],"state":"running","next":{"action":"none","text":""},"tasks":[],
         "ship":{"goalId":9,"state":"stopped","by":"you","startedAt":1,"updatedAt":2,"parts":[]}},
        {"id":10,"title":"Stopped, done again","repos":["app"],"state":"done","next":{"action":"review","text":""},"tasks":[],
         "ship":{"goalId":10,"state":"needs-you","by":"you","startedAt":1,"updatedAt":2,"note":"out of fix rounds","parts":[]}},
        {"id":11,"title":"Closed","repos":["app"],"state":"closed","closedAt":5,"next":{"action":"none","text":"Closed"},"tasks":[],
         "ship":{"goalId":11,"state":"shipping","by":"you","startedAt":1,"updatedAt":2,"parts":[]}}]}""")

    @Test
    fun readsAGoalsShipAndEachPullRequest() {
        val g = goals.first { it.id == 7L }
        val ship = g.ship!!
        assertEquals("approve", g.nextAction)
        assertEquals("awaiting-approval", ship.state)
        assertEquals("night", ship.by)
        assertEquals(200L, ship.updatedAt)
        assertEquals("green; waiting for an approval", ship.note)
        // A part without a repo is not one Sindri would have opened.
        assertEquals(listOf("app", "api", "web"), ship.parts.map { it.repo })

        val (app, api, web) = ship.parts
        assertTrue(app.native)
        assertEquals("abc", app.approvedSha)
        assertEquals("2.1.340", app.nativeVersion)
        assertEquals("CI passing · waiting for review · Claude's /ship watching", Ships.partLine(app))
        assertFalse(Ships.partWantsYou(app))

        assertFalse(api.native)
        assertTrue(api.fixing && api.conflicts)
        assertEquals("CI failing · changes requested · conflicts · fixing · fix 2 of 3 · Claude's /ship stalled; Sindri took over",
            Ships.partLine(api, maxRounds = 3))
        assertEquals("2 fixes", Ships.partLine(api.copy(ci = null, review = null, conflicts = false, fixing = false, nativeState = null)))
        assertTrue(Ships.partWantsYou(api))

        assertNull(web.url)
        assertEquals("push refused", web.error)
        assertEquals("no pull request", Ships.partLine(web))
        assertTrue(Ships.partWantsYou(web))
        assertEquals("merged", Ships.partLine(api.copy(merged = true, fixing = false, rounds = 0, nativeState = null)))
        assertFalse(Ships.partWantsYou(api.copy(merged = true)))

        assertNull(goals.first { it.id == 8L }.ship)
        assertNull(Ships.parseOne("""{"goalId":1}"""))
        assertNull(Ships.parseOne("not json"))
    }

    @Test
    fun offersShipApproveAndStopOnlyWhenSindriTakesThem() {
        val byId = goals.associateBy { it.id }
        // Awaiting approval: already shipping, so no second Ship; Approve and Stop.
        assertFalse(Ships.canShip(byId.getValue(7)))
        assertTrue(Ships.canApprove(byId.getValue(7)))
        assertTrue(Ships.stoppable(byId.getValue(7).ship))
        // Done and never shipped: Ship only.
        assertTrue(Ships.canShip(byId.getValue(8)))
        assertFalse(Ships.canApprove(byId.getValue(8)))
        assertFalse(Ships.stoppable(byId.getValue(8).ship))
        // Sindri ships only a done goal.
        assertFalse(Ships.canShip(byId.getValue(9)))
        assertFalse(Ships.stoppable(byId.getValue(9).ship))
        // A ship that needs you can be stopped, or shipped again.
        assertTrue(Ships.canShip(byId.getValue(10)))
        assertTrue(Ships.stoppable(byId.getValue(10).ship))
        // A closed goal is left alone.
        assertFalse(Ships.canShip(byId.getValue(11)))
        assertFalse(Ships.canApprove(byId.getValue(11)))

        assertTrue(Ships.wantsYou("awaiting-approval"))
        assertTrue(Ships.wantsYou("needs-you"))
        assertFalse(Ships.wantsYou("shipping"))
        assertEquals("Awaiting approval", Ships.label("awaiting-approval"))
        assertEquals("Shipping needs you", Ships.label("needs-you"))
    }

    private val settingsJson = """{"settings":{"maxRounds":3,"night":true,"native":"auto","nativeVersions":["2.1.340"],"nativeBroken":["2.1.331"],
        "nativePermissionMode":"acceptEdits"},"native":{"use":false,"version":"2.1.331","why":"2.1.331's /ship refused to start here"}}"""

    @Test
    fun readsShipSettingsAndTheProbe() {
        val setup = Ships.parseSetup(settingsJson)
        val s = setup.settings
        assertEquals(3, s.maxRounds)
        assertTrue(s.night)
        assertEquals("auto", s.native)
        assertEquals(listOf("2.1.340"), s.nativeVersions)
        assertEquals(listOf("2.1.331"), s.nativeBroken)
        assertEquals("acceptEdits", s.nativePermissionMode)
        assertFalse(setup.probe.use)
        assertEquals("Claude's /ship: not used: 2.1.331's /ship refused to start here", Ships.probeLine(setup.probe))
        assertEquals("Claude's /ship: used (2.1.340)", Ships.probeLine(ShipProbe(true, false, "2.1.340", null)))
        assertEquals("Claude's /ship: tried once on 2.1.341 at the next ship", Ships.probeLine(ShipProbe(true, true, "2.1.341", null)))
        assertEquals("up to 3 fix rounds · ships the night's goals · Claude's /ship tried on new versions", Ships.summary(s))
        assertEquals("up to 1 fix round · the night's goals wait for you · Claude's /ship never",
            Ships.summary(s.copy(maxRounds = 1, night = false, native = "off")))

        // Sindri's defaults when a field is missing.
        val bare = Ships.parseSetup("""{"settings":{},"native":{"use":true}}""").settings
        assertEquals(ShipSettings(3, true, "auto", emptyList(), emptyList(), "acceptEdits"), bare)
    }

    @Test
    fun sendsOnlyWhatChanged() {
        val s = Ships.parseSetup(settingsJson).settings
        assertEquals(0, Ships.patch(s, s).length())
        assertEquals("""{"maxRounds":10}""", Ships.patch(s, s.copy(maxRounds = 12)).toString())
        val p = Ships.patch(s, s.copy(night = false, native = "off", nativeBroken = emptyList(), nativePermissionMode = "plan"))
        assertEquals(setOf("night", "native", "nativeBroken", "nativePermissionMode"), p.keys().asSequence().toSet())
        assertEquals(0, p.getJSONArray("nativeBroken").length())
        assertFalse(p.getBoolean("night"))
        assertTrue(Ships.unsupported("VPS's sindri answered 404: not found"))
        assertFalse(Ships.unsupported("VPS's sindri answered 409: goal 7 is running"))
    }

    private class FakeClient : MachineClient(Machine("vps", "VPS", "vps.tail1234.ts.net"), "t") {
        val calls = mutableListOf<String>()
        override fun call(part: String, method: String, path: String, body: JSONObject?, timeoutMs: Int): String {
            calls += "$part $method $path${body?.let { " $it" } ?: ""}"
            return when {
                path == "/v1/settings/ship" -> settings
                path.endsWith("/ship/approve") -> """{"goalId":7,"state":"awaiting-approval","by":"you","startedAt":1,"updatedAt":3,"parts":[]}"""
                path.endsWith("/ship") && method == "DELETE" -> """{"goalId":7,"state":"stopped","by":"you","startedAt":1,"updatedAt":4,"note":"stopped; the pull requests stay open","parts":[]}"""
                path.endsWith("/ship") -> """{"goalId":7,"state":"shipping","by":"you","startedAt":1,"updatedAt":1,"parts":[{"repo":"app","agent":"a1","mode":"sindri","rounds":0}]}"""
                else -> "{}"
            }
        }
        var settings = """{"settings":{"maxRounds":3,"night":true,"native":"auto","nativeVersions":[],"nativeBroken":[],"nativePermissionMode":"acceptEdits"},"native":{"use":true}}"""
    }

    @Test
    fun shipsStopsApprovesAndChangesSettingsOnSindri() {
        val c = FakeClient()
        assertEquals("shipping", c.shipGoal(7)?.state)
        assertEquals("app", c.shipGoal(7)?.parts?.single()?.repo)
        assertEquals("stopped", c.stopShip(7)?.state)
        assertEquals(3L, c.approveShip(7)?.updatedAt)
        val setup = c.shipSettings()
        assertTrue(setup.probe.use)
        c.setShipSettings(Ships.patch(setup.settings, setup.settings.copy(maxRounds = 5)))
        assertEquals(listOf(
            "sindri POST /v1/goals/7/ship {}",
            "sindri POST /v1/goals/7/ship {}",
            "sindri DELETE /v1/goals/7/ship",
            "sindri POST /v1/goals/7/ship/approve {}",
            "sindri GET /v1/settings/ship",
            """sindri PATCH /v1/settings/ship {"maxRounds":5}""",
        ), c.calls)
    }
}
