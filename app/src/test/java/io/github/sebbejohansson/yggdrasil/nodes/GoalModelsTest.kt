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

    @Test fun catalogReadsSindrisAnswerAndFallsBackOtherwise() {
        val c = ModelCatalog.parse("""{"aliases":["opus","sonnet"],"auto":{"work":"opus","other":"haiku"},"fallback":"sonnet"}""")!!
        assertEquals(listOf("opus", "sonnet"), c.aliases)
        // An older Sindri's work/other stand in for plan, code and the rest.
        assertEquals("opus", c.autoPlan)
        assertEquals("opus", c.autoCode)
        assertEquals("haiku", c.autoOther)
        assertEquals("sonnet", c.fallback)
        assertNull(ModelCatalog.parse("not json"))
        assertNull(ModelCatalog.parse("""{"aliases":[]}"""))
        assertNotNull(Models.check("plan", "haiku", c.aliases))
        assertNull(Models.check("plan", "sonnet", c.aliases))
    }

    @Test fun catalogReadsAutoPerPhase() {
        val c = ModelCatalog.parse("""{"aliases":["opus","sonnet"],"auto":{"plan":"opus","code":"sonnet","default":"sonnet","work":"opus","other":"sonnet"},"fallback":""}""")!!
        assertEquals(listOf("opus", "sonnet", "sonnet"), listOf(c.autoPlan, c.autoCode, c.autoOther))
        // Without an answer: plan on opus, code and the rest on sonnet.
        assertEquals(listOf("opus", "sonnet", "sonnet"), ModelCatalog.BUILT_IN.let { listOf(it.autoPlan, it.autoCode, it.autoOther) })
    }

    @Test fun effectiveModelFollowsSindrisOrder() {
        val c = ModelCatalog("opus,sonnet,haiku".split(","), "opus", "sonnet", "sonnet", "haiku")
        assertEquals(Effective("haiku", "the machine's default"), Models.effective("plan", GoalModels(), c))
        assertEquals(Effective("opus", "Auto"), Models.effective("plan", GoalModels(auto = true), c))
        assertEquals(Effective("sonnet", "Auto"), Models.effective("code", GoalModels(auto = true), c))
        assertEquals(Effective("sonnet", "Auto"), Models.effective("default", GoalModels(auto = true), c))
        assertEquals(Effective("sonnet", "from Everything else"), Models.effective("plan", GoalModels(default = "sonnet", auto = true), c))
        assertEquals(Effective("haiku", "picked here"), Models.effective("plan", GoalModels(plan = "haiku", default = "opus"), c))
    }

    @Test fun pickerShowsCodeOnSonnetUnderAuto() {
        val auto = GoalModels(auto = true)
        listOf(ModelCatalog.BUILT_IN, ModelCatalog.parse("""{"aliases":["opus","sonnet"],"auto":{"plan":"opus","code":"sonnet","default":"sonnet"}}""")!!).forEach { c ->
            assertEquals("For every phase left on Default: plan on opus, code on sonnet, the other agents on sonnet.", Models.autoLine(c))
            assertEquals("Default \u00b7 opus", Models.defaultChip("plan", auto, c))
            assertEquals("Default \u00b7 sonnet", Models.defaultChip("code", auto, c))
            assertEquals("Default \u00b7 sonnet", Models.defaultChip("default", auto, c))
        }
    }
}
