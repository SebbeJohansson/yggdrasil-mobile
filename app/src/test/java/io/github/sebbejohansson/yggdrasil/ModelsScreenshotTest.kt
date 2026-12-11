package io.github.sebbejohansson.yggdrasil

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import io.github.sebbejohansson.yggdrasil.nodes.GoalModels
import io.github.sebbejohansson.yggdrasil.nodes.GoalModelsEditor
import io.github.sebbejohansson.yggdrasil.nodes.ModelCatalog
import io.github.sebbejohansson.yggdrasil.ui.Hud
import io.github.sebbejohansson.yggdrasil.ui.YggTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The model picker in a new goal: `app/build/screenshots/models*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xxhdpi")
class ModelsScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun picker() {
        compose.mainClock.autoAdvance = false
        val catalog = ModelCatalog(listOf("opus", "sonnet", "haiku", "fable"), "opus", "sonnet", "sonnet")
        compose.setContent {
            YggTheme {
                Box(Modifier.fillMaxSize().background(Hud.base).padding(14.dp)) {
                    GoalModelsEditor(GoalModels(plan = "opus", default = "haiku", auto = true), catalog) {}
                }
            }
        }
        Shots(compose).shot("models")
    }
}
