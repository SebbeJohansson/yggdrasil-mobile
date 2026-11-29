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
class CheckTest {
    private val goals = Goals.parse("""{"goals":[
        {"id":20,"title":"Dark mode","repos":["app","api"],"state":"verifying","next":{"action":"none","text":"Checking the goal in a fresh agent"},
         "tasks":[{"id":1,"repo":"app","agent":"a1","status":"done","branch":"ygg/dark-app"}],
         "check":{"goalId":20,"state":"checking","round":1,"signature":"a1:abc","agent":"chk-1","startedAt":100}},
        {"id":21,"title":"CSV export","repos":["app","api"],"state":"needs-you",
         "next":{"action":"answer","text":"The goal check needs you: out of rounds"},"tasks":[],
         "check":{"goalId":21,"state":"needs-you","round":3,"signature":"s","startedAt":1,"endedAt":9,"note":"out of rounds",
           "verdict":{"pass":false,
             "requirements":[{"text":"Export button on the list","met":true,"repo":"app"},
                             {"text":"Dates in ISO 8601","met":false,"repo":"api","why":"still dd/mm/yyyy in export.go"},
                             {"met":true},
                             {"text":"Docs","met":false}],
             "fixed":["typo in the button label",""],
             "sendBack":[{"repo":"api","missing":["ISO dates"]},{"missing":["no repo"]}],
             "visual":["the button overlaps the filter on a phone"]}}},
        {"id":22,"title":"Passed","repos":["app"],"state":"done","next":{"action":"review","text":"Review"},"tasks":[],
         "check":{"goalId":22,"state":"passed","round":0,"signature":"s","startedAt":1,"endedAt":2,
           "verdict":{"pass":true,"requirements":[{"text":"It works","met":true}]}}},
        {"id":23,"title":"Failed, still verifying","repos":["app"],"state":"verifying","next":{"action":"none","text":""},"tasks":[],
         "check":{"goalId":23,"state":"failed","round":1,"signature":"s","startedAt":1}},
        {"id":24,"title":"Needs you, not because of a check","repos":["app"],"state":"needs-you","next":{"action":"answer","text":"Answer it"},"tasks":[]},
        {"id":25,"title":"Shipping already","repos":["app"],"state":"needs-you","next":{"action":"none","text":""},"tasks":[],
         "check":{"goalId":25,"state":"needs-you","round":3,"signature":"s","startedAt":1},
         "ship":{"goalId":25,"state":"shipping","by":"you","startedAt":1,"updatedAt":2,"parts":[]}},
        {"id":26,"title":"Older Yggdrasil","repos":["app"],"state":"done","next":{"action":"review","text":""},"tasks":[],"check":{"goalId":26}},
        {"id":27,"title":"Closed","repos":["app"],"state":"needs-you","closedAt":5,"next":{"action":"none","text":""},"tasks":[],
         "check":{"goalId":27,"state":"needs-you","round":1,"signature":"s","startedAt":1}}]}""")

    private val byId = goals.associateBy { it.id }

    @Test
    fun readsAGoalsCheckAndItsVerdict() {
        val running = byId.getValue(20).check!!
        assertEquals("checking", running.state)
        assertEquals(1, running.round)
        assertEquals("chk-1", running.agent)
        assertNull(running.endedAt)
        assertNull(running.verdict)

        val c = byId.getValue(21).check!!
        assertEquals(9L, c.endedAt)
        assertEquals("out of rounds", c.note)
        val v = c.verdict!!
        assertFalse(v.pass)
        // A requirement with no text says nothing; it is left out.
        assertEquals(listOf("Export button on the list", "Dates in ISO 8601", "Docs"), v.requirements.map { it.text })
        assertEquals("still dd/mm/yyyy in export.go", v.requirements[1].why)
        assertEquals(listOf("typo in the button label"), v.fixed)
        assertEquals(listOf(CheckSendBack("api", listOf("ISO dates"))), v.sendBack)
        assertEquals(listOf("the button overlaps the filter on a phone"), v.visual)

        assertEquals("✓ Export button on the list (app)", Checks.requirementLine(v.requirements[0]))
        assertEquals("✗ Dates in ISO 8601 (api)", Checks.requirementLine(v.requirements[1]))
        assertEquals("✗ Docs", Checks.requirementLine(v.requirements[2]))
        assertEquals("3 failed checks · 1 of 3 met", Checks.summary(c))
        assertEquals("1 of 1 met", Checks.summary(byId.getValue(22).check!!))
        assertEquals("1 failed check", Checks.summary(running))

        // No state is no check; a goal from an older Yggdrasil has none.
        assertNull(byId.getValue(26).check)
        assertNull(byId.getValue(24).check)
        assertNull(Checks.parseOne("""{"goalId":1}"""))
        assertNull(Checks.parseOne("not json"))
        assertEquals("passed", Checks.parseOne("""{"goalId":1,"state":"passed","round":0,"signature":"x","startedAt":1}""")?.state)
    }

    @Test
    fun aGoalBeingCheckedIsStillMoving() {
        // verifying sorts with the running goals, ahead of ready to review, and is never in Done.
        val inPlay = Goals.inPlay(goals).map { it.id }
        assertTrue(20L in inPlay && 23L in inPlay)
        assertTrue(inPlay.indexOf(20L) < inPlay.indexOf(22L))
        assertTrue(inPlay.indexOf(21L) < inPlay.indexOf(20L))
        assertFalse(Goals.finished(goals).any { it.state == "verifying" })
        assertEquals("Moving: checking", Goals.LABEL["verifying"])
        assertEquals("Checking the goal in a fresh agent", byId.getValue(20).nextText)
        assertEquals("answer", byId.getValue(21).nextAction)
    }

    @Test
    fun offersCheckAgainAndShipAnywayOnlyWhenSindriTakesThem() {
        // Not while a check runs: Sindri answers 409.
        assertFalse(Checks.canRecheck(byId.getValue(20)))
        assertTrue(Checks.canRecheck(byId.getValue(21)))
        assertTrue(Checks.canRecheck(byId.getValue(22)))
        assertTrue(Checks.canRecheck(byId.getValue(23)))
        // Needs you for its agents, not a check: nothing to check yet.
        assertFalse(Checks.canRecheck(byId.getValue(24)))
        assertFalse(Checks.canRecheck(byId.getValue(27)))

        // Ship anyway only when the check holds it back.
        assertFalse(Checks.canShipAnyway(byId.getValue(20)))
        assertTrue(Checks.canShipAnyway(byId.getValue(21)))
        assertFalse(Checks.canShipAnyway(byId.getValue(22)))
        assertTrue(Checks.canShipAnyway(byId.getValue(23)))
        assertFalse(Checks.canShipAnyway(byId.getValue(24)))
        assertFalse(Checks.canShipAnyway(byId.getValue(25)))
        assertFalse(Checks.canShipAnyway(byId.getValue(27)))
        // A plain Ship stays for done goals only: a verifying one ships through force.
        assertTrue(Ships.canShip(byId.getValue(22)))
        assertFalse(Ships.canShip(byId.getValue(20)))
        assertFalse(Ships.canShip(byId.getValue(21)))

        assertTrue(Checks.wantsYou("failed") && Checks.wantsYou("needs-you"))
        assertFalse(Checks.wantsYou("checking") || Checks.wantsYou("passed"))
        assertEquals("The check needs you", Checks.label("needs-you"))
    }

    @Test
    fun readsAndChangesVerifySettings() {
        val s = Checks.parseSettings("""{"on":true,"maxRounds":2}""")
        assertEquals(VerifySettings(true, 2), s)
        // Sindri's defaults when a field is missing.
        assertEquals(VerifySettings(true, 3), Checks.parseSettings("{}"))
        assertEquals(0, Checks.patch(s, s).length())
        assertEquals("""{"maxRounds":10}""", Checks.patch(s, s.copy(maxRounds = 14)).toString())
        assertEquals("""{"on":false}""", Checks.patch(s, s.copy(on = false)).toString())
        assertEquals("finished goals are checked in a fresh agent · up to 2 rounds back to the parts", Checks.settingsSummary(s))
        assertEquals("finished goals are not checked", Checks.settingsSummary(s.copy(on = false)))
    }

    private class FakeClient : MachineClient(Machine("vps", "VPS", "vps.tail1234.ts.net"), "t") {
        val calls = mutableListOf<String>()
        override fun call(part: String, method: String, path: String, body: JSONObject?, timeoutMs: Int): String {
            calls += "$part $method $path${body?.let { " $it" } ?: ""}"
            return when {
                path == "/v1/settings/verify" -> """{"on":${method != "PATCH"},"maxRounds":3}"""
                path.endsWith("/check") -> """{"goalId":21,"state":"checking","round":3,"signature":"s","startedAt":5}"""
                path.endsWith("/ship") -> """{"goalId":21,"state":"shipping","by":"you","startedAt":1,"updatedAt":1,"parts":[]}"""
                else -> "{}"
            }
        }
    }

    @Test
    fun checksAgainShipsPastTheCheckAndChangesSettingsOnSindri() {
        val c = FakeClient()
        assertEquals("checking", c.recheckGoal(21)?.state)
        assertEquals("shipping", c.shipGoal(21, force = true)?.state)
        assertEquals("shipping", c.shipGoal(22)?.state)
        assertTrue(c.verifySettings().on)
        assertFalse(c.setVerifySettings(JSONObject().put("on", false)).on)
        assertEquals(listOf(
            "sindri POST /v1/goals/21/check {}",
            """sindri POST /v1/goals/21/ship {"force":true}""",
            "sindri POST /v1/goals/22/ship {}",
            "sindri GET /v1/settings/verify",
            """sindri PATCH /v1/settings/verify {"on":false}""",
        ), c.calls)
    }
}
