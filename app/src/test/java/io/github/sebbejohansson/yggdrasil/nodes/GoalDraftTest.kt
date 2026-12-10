package io.github.sebbejohansson.yggdrasil.nodes

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GoalDraftTest {
    private val answer = "Here is a goal.\n\n```goal\n{\"title\":\"Old\",\"context\":\"x\"}\n```\nOr better:\n```goal\n{\"title\":\"Store snapshots\",\"repos\":[\"svc-brand-api\"],\"context\":\"Goal: a\\n\\nDone when: b\"}\n```"

    @Test fun theLastGoalBlockWins() {
        val d = GoalDrafts.of(answer)!!
        assertEquals("Store snapshots", d.title)
        assertEquals(listOf("svc-brand-api"), d.repos)
        assertEquals("Goal: a\n\nDone when: b", d.context)
    }

    @Test fun noBlockOrNoTitleIsNoGoal() {
        assertNull(GoalDrafts.of("just prose"))
        assertNull(GoalDrafts.of("```goal\n{\"title\":\" \"}\n```"))
        assertNull(GoalDrafts.of("```goal\nnot json\n```"))
    }

    @Test fun readsTheMadeGoal() {
        val (d, id) = GoalDrafts.parseMade("""{"draft":{"title":"T","repos":["a"],"context":"c"},"goal":{"id":42}}""")!!
        assertEquals("T", d.title)
        assertEquals(42L, id)
        assertNull(GoalDrafts.parseMade("""{"draft":{"title":"T"}}"""))
    }

    @Test fun requestCarriesTheAnswerAndChat() {
        val b = GoalDrafts.requestBody("hello", "phone-3")
        assertEquals("hello", b.getString("text"))
        assertEquals("phone-3", b.getString("session"))
    }
}
