package io.github.sebbejohansson.yggdrasil

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import io.github.sebbejohansson.yggdrasil.nodes.CheckRequirement
import io.github.sebbejohansson.yggdrasil.nodes.CheckCard
import io.github.sebbejohansson.yggdrasil.nodes.CheckVerdict
import io.github.sebbejohansson.yggdrasil.nodes.GoalCheck
import io.github.sebbejohansson.yggdrasil.nodes.MachineGoal
import io.github.sebbejohansson.yggdrasil.nodes.ReadTarget
import io.github.sebbejohansson.yggdrasil.saga.DeviceSessions
import io.github.sebbejohansson.yggdrasil.ui.Hud
import io.github.sebbejohansson.yggdrasil.ui.YggTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A goal's Check card with its Read session button: `app/build/screenshots/check*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xxhdpi")
class CheckScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun readSession() {
        compose.mainClock.autoAdvance = false
        val check = GoalCheck(
            goalId = 7, state = "passed", round = 0, signature = "abc", agent = "check-7", startedAt = 1, endedAt = 2, note = null,
            verdict = CheckVerdict(
                pass = true,
                requirements = listOf(CheckRequirement("Solve Day 1: multiply the three most frequent IDs", true, null, null)),
                fixed = emptyList(), sendBack = emptyList(), visual = emptyList(),
            ),
        )
        val goal = MachineGoal(7, "Try the challenge", listOf("advent"), "done", "review", "Review the branch", emptyList(), check = check)
        val d = DeviceSessions("laptop", Instant.EPOCH, emptyList(), emptyList(), emptyList(), emptyList(), false, emptyMap(), label = "Laptop", direct = true)
        var read: ReadTarget? = null
        compose.setContent {
            YggTheme {
                Box(Modifier.fillMaxSize().background(Hud.base).padding(14.dp)) {
                    CheckCard(d, goal, check, busy = false, onRead = { read = it }, act = { _, _, _ -> })
                }
            }
        }
        val shots = Shots(compose)
        shots.shot("check")
        compose.onNodeWithText("Read session").performClick()
        assertEquals("check-7", read?.session)
    }
}
