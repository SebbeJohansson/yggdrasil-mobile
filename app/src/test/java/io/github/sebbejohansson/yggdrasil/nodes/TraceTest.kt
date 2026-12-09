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
class TraceTest {
    private val text = listOf(
        """ial line cut off"}""",
        """{"type":"user","timestamp":"2026-11-24T10:00:00Z","message":{"content":"Fix the build"}}""",
        """{"type":"assistant","timestamp":"2026-11-24T10:00:05Z","message":{"usage":{"output_tokens":120},"content":[{"type":"thinking","thinking":"CI first."},{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"npm test"}}]}}""",
        """{"type":"user","timestamp":"2026-11-24T10:00:12Z","message":{"content":[{"type":"tool_result","tool_use_id":"t1","is_error":true,"content":"1 failing"}]}}""",
        """{"type":"assistant","isSidechain":true,"message":{"content":[{"type":"text","text":"a subagent"}]}}""",
        """{"type":"assistant","timestamp":"2026-11-24T10:00:20Z","message":{"content":[{"type":"text","text":"Fixed."}]}}""",
    ).joinToString("\n")

    @Test
    fun `builds steps with the gap before each and a tool's time until its result`() {
        val steps = Trace.build(text)
        assertEquals(listOf("PROMPT", "THINKING", "TOOL", "TEXT"), steps.map { it.kind.name })
        assertNull(steps[0].durationMs)
        assertEquals(5_000L, steps[1].durationMs)
        assertEquals(120, steps[1].tokens)
        val tool = steps[2]
        assertEquals("Bash", tool.tool)
        assertEquals("npm test", tool.summary)
        assertEquals(7_000L, tool.durationMs)
        assertTrue(tool.error)
        assertTrue(tool.detail!!.contains("→ 1 failing"))
        // The reply follows the result, 8 s later.
        assertEquals(8_000L, steps[3].durationMs)
        assertFalse(steps[3].error)
    }

    @Test
    fun `sums a trace up and formats durations`() {
        val sum = Trace.summarise(Trace.build(text))
        assertEquals(TraceSummary(4, 1, 1, 20_000, 120), sum)
        assertEquals("4 steps · 1 tools · 1 failed · 20.0s · 120 tokens out", traceLine(sum))
        assertEquals("65ms", Trace.duration(65))
        assertEquals("1m 05s", Trace.duration(65_000))
        assertEquals("1h 02m", Trace.duration(3_720_000))
    }
}
