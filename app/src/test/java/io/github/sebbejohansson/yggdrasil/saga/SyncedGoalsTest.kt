package io.github.sebbejohansson.yggdrasil.saga

import android.app.Application
import io.github.sebbejohansson.yggdrasil.nodes.Goals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A machine's goals as its Sága sends them in `sindri.sessions` (Yggdrasil's saga/goals.go). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SyncedGoalsTest {
    private val body = """{"at":10,"sessions":[],"cloud":[],"projects":[],"driveFrom":[],"herdr":false,"goals":[
        {"id":3,"at":1,"title":"Fix login","repos":["app","api"],"state":"running",
         "next":{"action":"none","text":"Agents are working on api"},"lastActivity":9,
         "parts":[{"repo":"app","kind":"code","status":"done","branch":"agent/login","lastActivity":8,"result":"Fixed the redirect"},
                  {"repo":"api","kind":"code","status":"running","lastActivity":9},{"repo":"broken"}],
         "check":{"state":"failed","round":1,"pass":false,"endedAt":5},
         "ship":{"state":"shipping","parts":[{"repo":"app","url":"https://github.com/me/app/pull/7","ci":"pending"}]}},
        {"id":4,"at":2,"title":"Answer me","repos":["app"],"state":"needs-you","next":{"action":"answer","text":"Answer the app agent"},"parts":[]},
        {"id":5,"at":3,"title":"Old","repos":[],"state":"closed","closedAt":4,"next":{"action":"none","text":"Closed"},"parts":[]},
        {"title":"no id"}
    ]}"""

    @Test fun readsTheGoalsAMachineSentThroughMimir() {
        val d = DeviceSessions.parse("laptop", body, 10)!!
        assertEquals(listOf(3L, 4L, 5L), d.goals.map { it.id })
        val running = d.goals[0]
        assertEquals("running", running.state)
        assertEquals("Agents are working on api", running.nextText)
        assertEquals(2, running.parts.size)
        assertEquals("agent/login", running.parts[0].branch)
        assertEquals("Fixed the redirect", running.parts[0].result)
        assertEquals("failed", running.check!!.state)
        assertEquals(1, running.check!!.round)
        assertEquals("https://github.com/me/app/pull/7", running.ship!!.parts.single().url)
        assertFalse(running.closed)
        assertTrue(d.goals[2].closed)
    }

    @Test fun sortsThemAsTheGoalsListDoes() {
        val d = DeviceSessions.parse("laptop", body, 10)!!
        assertEquals(listOf(4L, 3L), Goals.inPlay(d.goals).map { it.id })
        assertEquals(listOf(5L), Goals.finished(d.goals).map { it.id })
    }

    @Test fun aMachineWhoseSagaIsOlderHasNoGoals() {
        val d = DeviceSessions.parse("laptop", """{"at":10,"sessions":[]}""", 10)!!
        assertTrue(d.goals.isEmpty())
        assertNull(d.goals.firstOrNull())
    }
}
