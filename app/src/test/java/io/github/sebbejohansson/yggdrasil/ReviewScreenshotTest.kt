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
import io.github.sebbejohansson.yggdrasil.nodes.GoalReview
import io.github.sebbejohansson.yggdrasil.nodes.MergeState
import io.github.sebbejohansson.yggdrasil.nodes.ReviewCommit
import io.github.sebbejohansson.yggdrasil.nodes.ReviewFile
import io.github.sebbejohansson.yggdrasil.nodes.ReviewHold
import io.github.sebbejohansson.yggdrasil.nodes.ReviewTests
import io.github.sebbejohansson.yggdrasil.nodes.ReviewView
import io.github.sebbejohansson.yggdrasil.ui.Hud
import io.github.sebbejohansson.yggdrasil.ui.YggTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A goal part's branch review, as the goal dialog shows it: `app/build/screenshots/review*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xxhdpi")
class ReviewScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val review = GoalReview(
        branch = "agent/alerts-snooze", base = "main", merged = false, conflicts = emptyList(),
        commits = listOf(ReviewCommit("a1b2c3d", "Snooze an alert until tomorrow morning")),
        files = listOf(
            ReviewFile("app/src/main/java/io/github/example/yggdrasil/gjallar/Snooze.kt", 3, 1),
            ReviewFile("README.md", 1, 0),
            ReviewFile("package-lock.json", 912, 40),
        ),
        diff = """diff --git a/app/src/main/java/io/github/example/yggdrasil/gjallar/Snooze.kt b/app/src/main/java/io/github/example/yggdrasil/gjallar/Snooze.kt
            |index 1111111..2222222 100644
            |--- a/app/src/main/java/io/github/example/yggdrasil/gjallar/Snooze.kt
            |+++ b/app/src/main/java/io/github/example/yggdrasil/gjallar/Snooze.kt
            |@@ -4,4 +4,6 @@ object Snooze {
            |     fun until(now: Instant): Instant {
            |-        return now.plusSeconds(3600)
            |+        val morning = now.atZone(zone).plusDays(1).withHour(8)
            |+        return morning.toInstant()
            |+        // An alert snoozed at night stays quiet until you are up.
            |     }
            |diff --git a/README.md b/README.md
            |--- a/README.md
            |+++ b/README.md
            |@@ -1 +1,2 @@
            | # Alerts
            |+Snooze holds one until morning.""".trimMargin(),
        diffTruncated = false, uncommitted = emptyList(),
        head = "a1b2c3d", behind = 3,
        asked = "Snooze an alert until the morning",
        report = "Snooze now holds an alert until 08:00 the next day.",
        notDone = listOf("the Huginn rule: it needs a token only you can make"),
        tests = ReviewTests("passed", "npm run test", "a1b2c3d", current = true, exitCode = 0),
        held = ReviewHold("goal 7 has not been checked yet; it merges once a fresh check passes on this branch (merge anyway to skip it)", canForce = true),
        omitted = mapOf("package-lock.json" to "generated"),
    )

    @Test fun heldByTheCheck() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            YggTheme {
                Box(Modifier.fillMaxSize().background(Hud.base).padding(14.dp)) {
                    ReviewView(
                        review, null, { Result.failure(Exception("none")) },
                        MergeState(),
                        merging = false, onMerge = {}, onPullRequest = {},
                    )
                }
            }
        }
        val shots = Shots(compose)
        shots.shot("review")
        // Settled after each tap: the layout moves under the next one.
        for (tap in listOf("README.md", "app/src/main/java/io/github/example/yggdrasil/gjallar/Snooze.kt", "Merge anyway")) {
            compose.onNodeWithText(tap).performClick()
            shots.settle(minMs = 500)
        }
        shots.capture("review-open")
    }
}
