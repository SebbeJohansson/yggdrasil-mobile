package io.github.sebbejohansson.yggdrasil.nodes

import android.app.Application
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
class GoalWorkTest {
    @Test
    fun aGoalShowsItsCurrentPartsAndWhetherItIsClosed() {
        val goals = Goals.parse("""{"goals":[
            {"id":3,"title":"Fix login","repos":["app","api"],"state":"needs-you","closedAt":null,
             "next":{"action":"answer","text":"api asks you","agent":"a2"},
             "tasks":[
               {"id":1,"repo":"app","agent":"a1-old","status":"failed"},
               {"id":2,"repo":"api","agent":"a2","status":"needs-you","branch":"ygg/login-api"},
               {"id":4,"repo":"app","agent":"a1","status":"done","branch":"ygg/login-app","merged":true,"result":"**Done**"}]},
            {"id":2,"title":"Old","repos":["app"],"state":"closed","closedAt":1700,"next":{"action":"none","text":""},"tasks":[]},
            {"id":1,"title":"Shipped","repos":["app"],"state":"merged","next":{"action":"none","text":""},"tasks":[]}]}""")
        val g = goals.first()
        // A restarted part's older agent is history.
        assertEquals(listOf("a2", "a1"), g.parts.map { it.agent })
        assertEquals("a2", g.nextAgent)
        assertTrue(g.parts[1].merged)
        assertEquals("ygg/login-api", g.parts[0].branch)
        assertFalse(g.closed)
        assertTrue(goals[1].closed)
        assertEquals(listOf(3L), Goals.inPlay(goals).map { it.id })
        assertEquals(listOf(2L, 1L), Goals.finished(goals).map { it.id })
        assertEquals("waiting on Claude usage", Goals.partLabel("scheduled"))
        assertEquals("all", Goals.defaultAssignee("github"))
        assertEquals("mine", Goals.defaultAssignee("linear"))
    }

    @Test
    fun anAgentWaitingOnQuestionsOrATool() {
        val a = GoalWork.parseAgent("""{"id":"a2","status":"needs-approval","asksYou":true,"lastText":"Which DB?","pending":[
            {"requestId":"r1","toolName":"AskUserQuestion","summary":"","at":1,"questions":[
              {"question":"Which database?","header":"DB","multiSelect":false,"options":[{"label":"Postgres"},{"label":"SQLite"}]},
              {"question":"Which checks?","multiSelect":true,"options":[{"label":"lint"},{"label":"test"}]}]},
            {"requestId":"r2","toolName":"Bash","summary":"npm test","at":2}]}""")
        assertEquals(2, a.pending.size)
        assertTrue(a.pending[0].isQuestion)
        assertFalse(a.pending[1].isQuestion)
        assertEquals(listOf("Postgres", "SQLite"), a.pending[0].questions[0].options)
        assertFalse(a.working)

        val qs = a.pending[0].questions
        // Not all answered yet.
        assertNull(GoalWork.answers(qs, mapOf("Which database?" to setOf("SQLite")), emptyMap()))
        assertEquals(
            mapOf("Which database?" to "SQLite", "Which checks?" to "lint, test"),
            GoalWork.answers(qs, mapOf("Which database?" to setOf("SQLite"), "Which checks?" to setOf("test", "lint")), emptyMap()),
        )
        // Your own words win over a pick.
        assertEquals("Postgres 16", GoalWork.answers(qs, mapOf("Which checks?" to setOf("lint")), mapOf("Which database?" to " Postgres 16 "))!!["Which database?"])
    }

    @Test
    fun aBranchToReview() {
        val r = GoalWork.parseReview("""{"repo":"app","path":"/w","branch":"ygg/x","base":"main","baseCommit":"abc","worktreeExists":true,"branchExists":true,
            "merged":false,"conflicts":[],"commits":[{"hash":"1234567890","subject":"Fix it","at":1,"merged":false}],
            "files":[{"path":"a.kt","added":12,"removed":3},{"path":"logo.png","added":null,"removed":null}],
            "diff":"diff --git a b\n@@ -1 +1 @@\n-old\n+new","diffTruncated":false,"uncommitted":[],"checkout":{"branch":"main","dirty":false}}""")
        assertTrue(r.mergeable)
        assertEquals("1234567", r.commits[0].hash)
        assertEquals("+12 −3", GoalWork.fileChange(r.files[0]))
        assertEquals("binary", GoalWork.fileChange(r.files[1]))
        assertEquals(listOf('f', 'h', '-', '+'), r.diff.lines().map(GoalWork::lineKind))
        assertFalse(r.copy(conflicts = listOf("a.kt")).mergeable)
        assertFalse(r.copy(merged = true).mergeable)
    }

    @Test
    fun aBranchsScreenshotsPairUpByView() {
        val r = GoalWork.parseReview("""{"branch":"ygg/x","base":"main","merged":false,"conflicts":[],"commits":[],"files":[],
            "diff":"","diffTruncated":false,"uncommitted":[],"screenshots":[
              {"name":"settings.png","url":"/v1/agents/a1/screenshots/settings.png","view":"settings"},
              {"name":"settings.before.png","url":"/v1/agents/a1/screenshots/settings.before.png","view":"settings","before":true},
              {"name":"Alerts.png","url":"/v1/agents/a1/screenshots/Alerts.png","view":"Alerts"},
              {"name":"home.before.jpg","url":"/v1/agents/a1/screenshots/home.before.jpg"},
              {"url":"/v1/agents/a1/screenshots/nameless.png","view":"nameless"},
              "not an object"]}""")
        // No name, nothing to fetch; a missing view and before come from the name, as Sindri makes them.
        assertEquals(listOf("settings.png", "settings.before.png", "Alerts.png", "home.before.jpg"), r.screenshots.map { it.name })
        assertEquals(ReviewShot("home.before.jpg", "/v1/agents/a1/screenshots/home.before.jpg", "home", true), r.screenshots[3])
        assertFalse(r.screenshots[0].before)

        val rows = GoalWork.shotRows(r.screenshots)
        // Sorted by view, case aside; a missing side is null.
        assertEquals(listOf("Alerts", "home", "settings"), rows.map { it.view })
        assertNull(rows[0].before)
        assertEquals("Alerts.png", rows[0].after?.name)
        assertEquals("home.before.jpg", rows[1].before?.name)
        assertNull(rows[1].after)
        assertEquals("settings.before.png" to "settings.png", rows[2].before?.name to rows[2].after?.name)
    }

    @Test
    fun aReviewWithoutScreenshotsHasNone() {
        val r = GoalWork.parseReview("""{"branch":"ygg/x","base":"main","commits":[],"files":[]}""")
        assertTrue(r.screenshots.isEmpty())
        assertTrue(GoalWork.shotRows(r.screenshots).isEmpty())
        assertTrue(GoalWork.parseReview("""{"branch":"ygg/x","screenshots":null}""").screenshots.isEmpty())
        // Two of one side keep the first.
        val twice = listOf(ReviewShot("a.png", "", "a", false), ReviewShot("a.jpg", "", "a", false))
        assertEquals(listOf(ShotRow("a", null, twice[0])), GoalWork.shotRows(twice))
    }

    @Test
    fun aDiffIsCutByFile() {
        val diff = "diff --git a/a.kt b/a.kt\n--- a/a.kt\n+++ b/a.kt\n+one\ndiff --git a/old.md b/docs/new.md\nrename from old.md\n"
        val files = GoalWork.fileDiffs(diff)
        assertEquals(listOf("a.kt", "docs/new.md"), files.keys.toList())
        assertEquals(listOf("diff --git a/a.kt b/a.kt", "--- a/a.kt", "+++ b/a.kt", "+one"), files["a.kt"])
        assertTrue(GoalWork.fileDiffs("").isEmpty())
        // numstat's two ways of writing a rename.
        assertEquals("docs/new.md", GoalWork.newPath("old.md => docs/new.md"))
        assertEquals("src/b/x.kt", GoalWork.newPath("src/{a => b}/x.kt"))
        assertEquals("src/x.kt", GoalWork.newPath("src/{old => }/x.kt"))
        assertEquals("a.kt", GoalWork.newPath("a.kt"))
    }

    @Test
    fun aReviewsTotalsAndWhatTheCheckHoldsBack() {
        assertEquals("2 files · +3 −1", GoalWork.totals(listOf(ReviewFile("a", 3, 1), ReviewFile("b.png", null, null))))
        assertEquals("1 file · +0 −0", GoalWork.totals(listOf(ReviewFile("b.png", null, null))))
        assertTrue(GoalWork.mergeHeldByCheck("x's sindri answered 409: goal 7 has not been checked yet (merge anyway to skip it)"))
        assertFalse(GoalWork.mergeHeldByCheck("goal 7 is being checked in a fresh agent; merge once the check passes"))
    }

    @Test
    fun aDiffLosesOnlyItsHeader() {
        assertEquals(
            listOf("@@ -1 +1 @@", "--- a removed line starting with dashes", "+new"),
            GoalWork.body(listOf("diff --git a/a b/a", "index 1..2", "--- a/a", "+++ b/a", "@@ -1 +1 @@", "--- a removed line starting with dashes", "+new")),
        )
        assertEquals(listOf("rename from a", "rename to b"), GoalWork.body(listOf("diff --git a/a b/b", "rename from a", "rename to b")))
    }

    @Test
    fun aReviewSaysWhatYouNeedToDecide() {
        val r = GoalWork.parseReview("""{"branch":"x","base":"main","commits":[{"hash":"abc1234","subject":"s"}],
            "head":"abc1234","behind":3,"asked":"Add a button","report":"Added.","notDone":["the rule: needs a token"],
            "tests":{"status":"failed","command":"npm run test","head":"0ddba11","current":false,"exitCode":1},
            "held":{"reason":"goal 2 is being checked","canForce":false},
            "omitted":[{"path":"yarn.lock","why":"generated"}]}""")
        assertEquals("abc1234", r.head)
        assertEquals(3, r.behind)
        assertEquals("Add a button", r.asked)
        assertEquals("Added.", r.report)
        assertEquals(listOf("the rule: needs a token"), r.notDone)
        assertEquals("Tests failed (exit 1): npm run test · on 0ddba11, the branch has moved since", GoalWork.testsLine(r.tests!!))
        assertEquals(ReviewHold("goal 2 is being checked", false), r.held)
        assertEquals(mapOf("yarn.lock" to "generated"), r.omitted)
        assertTrue(r.settling)

        // An older Sindri sends none of it.
        val old = GoalWork.parseReview("""{"branch":"x","base":"main"}""")
        assertNull(old.head)
        assertNull(old.tests)
        assertNull(old.held)
        assertEquals(0, old.behind)
        assertTrue(old.notDone.isEmpty() && old.omitted.isEmpty())
        assertFalse(old.settling)
    }
}
