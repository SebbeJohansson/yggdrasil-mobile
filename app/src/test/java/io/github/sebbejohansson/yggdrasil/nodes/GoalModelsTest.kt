package io.github.sebbejohansson.yggdrasil.nodes

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Application

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GoalModelsTest {
    @Test fun aliasesAndFullIdsPassAndEverythingElseIsRefused() {
        assertNull(Models.check("plan", ""))
        assertNull(Models.check("plan", "opus"))
        assertNull(Models.check("code", "claude-example-1"))
        assertNull(Models.check("code", "claude-sonnet-4-5[1m]"))
        assertNotNull(Models.check("code", "claude-Opus"))
        assertNotNull(Models.check("code", "claude-" + "a".repeat(70)))
        assertNotNull(Models.check("code", "gpt-4"))
        assertNotNull(Models.check("default", "Opus 5"))
        assertTrue(Models.check("default", "nope")!!.startsWith("models.default"))
    }

    @Test fun newGoalIsCheckedForModelsToo() {
        assertNotNull(Goals.checkNew("t", listOf("a"), GoalModels(code = "bad id")))
        assertNull(Goals.checkNew("t", listOf("a"), GoalModels(code = "sonnet", auto = true)))
    }

    @Test fun bodyHasOnlySetPhasesAndAuto() {
        val j = GoalModels(plan = "opus", default = "sonnet", auto = true).toJson()
        assertEquals(setOf("plan", "default"), j.getJSONObject("models").keys().asSequence().toSet())
        assertTrue(j.getBoolean("autoModel"))
        assertEquals(0, GoalModels().toJson().getJSONObject("models").length())
    }

    @Test fun goalReadsModelsAndWhatTheyResolvedTo() {
        val g = Goals.parseOne("""{"id":3,"title":"t","repos":[],"models":{"code":"opus","plan":""},"autoModel":true,
            "resolvedModels":{"plan":{"model":"opus","rule":"auto"},"code":{"model":"opus","rule":"models.code"},"default":{"model":"","rule":"fallback"}}}""")!!
        assertEquals(GoalModels(code = "opus", auto = true), g.models)
        assertEquals("plan: opus (auto)", Models.describe("plan", g.resolvedModels.getValue("plan")))
        assertEquals("code: opus (set for this goal)", Models.describe("code", g.resolvedModels.getValue("code")))
        assertEquals("default: its own default (the machine's default)", Models.describe("default", g.resolvedModels.getValue("default")))
    }

    @Test fun olderSindriWithoutTheFieldsStillParses() {
        val g = Goals.parseOne("""{"id":3,"title":"t","repos":[]}""")!!
        assertEquals(GoalModels(), g.models)
        assertTrue(g.resolvedModels.isEmpty())
    }

    @Test fun aPlanningPartReadsAsPlanning() {
        val g = Goals.parseOne("""{"id":3,"title":"t","repos":["a"],"tasks":[{"id":5,"repo":"a","agent":"p1","status":"running","kind":"plan"}]}""")!!
        assertEquals("plan", g.parts.single().kind)
        assertEquals("planning", Goals.partLabel("running", "plan"))
        assertEquals("working", Goals.partLabel("running"))
    }
}
