package io.github.sebbejohansson.yggdrasil.nodes

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GoalDraftTest {
    private val answer = """Use this as the goal:

> **Goal:** Store snapshots in Table Storage instead of the local cache file. A restart then loads the last one.
>
> **Done when:** a restart serves the last stored snapshot.

Open question: should the unused SQL database be dropped?"""

    @Test fun readsSindrisDraft() {
        val d = GoalDrafts.parse("""{"title":" Store snapshots ","context":"Goal: x","repos":["svc-brand-api"],"source":"ask:phone-3","open":["drop SQL?"]}""")!!
        assertEquals("Store snapshots", d.title)
        assertEquals(listOf("svc-brand-api"), d.repos)
        assertEquals("ask:phone-3", d.source)
        assertEquals(listOf("drop SQL?"), d.open)
    }

    @Test fun aDraftWithoutATitleIsNotOne() {
        assertNull(GoalDrafts.parse("""{"title":"  ","context":"x"}"""))
        assertNull(GoalDrafts.parse("not json"))
    }

    @Test fun splitsTheAnswerWhenSindriCannot() {
        val d = GoalDrafts.local(answer, "phone-3")!!
        assertEquals("Store snapshots in Table Storage instead of the local cache file.", d.title)
        assertTrue(d.context.startsWith("**Goal:**"))
        assertTrue("Done when" in d.context)
        assertEquals(listOf("should the unused SQL database be dropped?"), d.open)
        assertEquals("ask:phone-3", d.source)
        assertTrue("Open question" !in d.context)
    }

    @Test fun anAnswerWithoutGoalIsAllContext() {
        val d = GoalDrafts.local("Fix the login redirect. It loops.", null)!!
        assertEquals("Fix the login redirect.", d.title)
        assertEquals("ask", d.source)
        assertNull(GoalDrafts.local("   ", null))
    }

    @Test fun requestCarriesTheWordsAndChat() {
        val b = GoalDrafts.requestBody("hello", "phone-3")
        assertEquals("hello", b.getString("text"))
        assertEquals("phone-3", b.getString("session"))
        assertTrue(!GoalDrafts.requestBody("hello", null).has("session"))
    }
}
