package io.github.sebbejohansson.yggdrasil

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import io.github.sebbejohansson.yggdrasil.nodes.Trace
import io.github.sebbejohansson.yggdrasil.nodes.TraceList
import io.github.sebbejohansson.yggdrasil.ui.Hud
import io.github.sebbejohansson.yggdrasil.ui.YggTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A session's trace: `app/build/screenshots/trace*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xxhdpi")
class TraceScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val text = listOf(
        """{"type":"user","timestamp":"2026-11-24T10:00:00Z","message":{"content":"Fix the failing build and tell me what was wrong"}}""",
        """{"type":"assistant","timestamp":"2026-11-24T10:00:05Z","message":{"usage":{"output_tokens":120},"content":[{"type":"thinking","thinking":"Look at CI first, then the test output."},{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"npm test"}}]}}""",
        """{"type":"user","timestamp":"2026-11-24T10:00:12Z","message":{"content":[{"type":"tool_result","tool_use_id":"t1","is_error":true,"content":"1 failing: auth.spec.ts expected 200, got 401"}]}}""",
        """{"type":"assistant","timestamp":"2026-11-24T10:00:20Z","message":{"usage":{"output_tokens":340},"content":[{"type":"tool_use","id":"t2","name":"Edit","input":{"file_path":"src/auth.ts","old_string":"a","new_string":"b"}}]}}""",
        """{"type":"user","timestamp":"2026-11-24T10:00:21Z","message":{"content":[{"type":"tool_result","tool_use_id":"t2","content":"File edited"}]}}""",
        """{"type":"assistant","timestamp":"2026-11-24T10:01:40Z","message":{"usage":{"output_tokens":90},"content":[{"type":"text","text":"Fixed: the test sent no Authorization header.\n\nI added it and the suite passes."}]}}""",
    ).joinToString("\n")

    @Test fun trace() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            YggTheme {
                Box(Modifier.fillMaxSize().background(Hud.base).padding(14.dp)) {
                    TraceList(Trace.build(text), startOpen = setOf(2))
                }
            }
        }
        Shots(compose).shot("trace")
    }
}
