package io.github.sebbejohansson.yggdrasil.nodes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import io.github.sebbejohansson.yggdrasil.ui.Hud
import io.github.sebbejohansson.yggdrasil.ui.HudButton
import io.github.sebbejohansson.yggdrasil.ui.HudButtonKind
import io.github.sebbejohansson.yggdrasil.ui.HudLabel
import io.github.sebbejohansson.yggdrasil.ui.HudText
import io.github.sebbejohansson.yggdrasil.ui.HudTextField

/**
 * Picks a model per phase (plan, code, default) from the aliases or a typed
 * full id, and the Auto switch. A phase left on "unset" falls to default, then
 * to Auto, then to the machine's own setting; a bad value is named here
 * (Models.check) so it is caught before the request, as Sindri refuses it at
 * creation and never mid-run.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalModelsEditor(models: GoalModels, enabled: Boolean = true, onChange: (GoalModels) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MODEL_PHASES.forEach { phase ->
            val value = models[phase].orEmpty()
            HudLabel(when (phase) {
                "plan" -> "Plan model"
                "code" -> "Code model"
                else -> "Other agents (checks)"
            }, color = Hud.overlay2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HudButton("unset", { onChange(models.with(phase, null)) },
                    kind = if (value.isEmpty()) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = enabled)
                Models.ALIASES.forEach { a ->
                    HudButton(a, { onChange(models.with(phase, a)) },
                        kind = if (value == a) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = enabled)
                }
            }
            HudTextField(value, { onChange(models.with(phase, it.trim().ifEmpty { null })) },
                placeholder = "or a full model id, starting with claude-", maxLines = 1)
            Models.check(phase, value)?.let { Text(it, style = HudText.small.copy(color = Hud.amber)) }
        }
        HudButton(if (models.auto) "Auto: on (work agents opus, the rest sonnet)" else "Auto: off",
            { onChange(models.copy(auto = !models.auto)) },
            kind = if (models.auto) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = enabled)
    }
}

/** A goal's models in its dialog: what each phase resolved to and why, and Change to edit and save them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalModelsCard(goal: MachineGoal, busy: Boolean, act: (String, String, (MachineClient) -> Unit) -> Unit) {
    var editing by remember(goal.id) { mutableStateOf(false) }
    var draft by remember(goal.id, goal.models) { mutableStateOf(goal.models) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HudLabel("Models")
        if (goal.resolvedModels.isEmpty()) {
            Text(if (goal.models.isSet) MODEL_PHASES.mapNotNull { p -> goal.models[p]?.let { "$p: $it" } }
                .plus(if (goal.models.auto) listOf("auto") else emptyList()).joinToString(" · ")
            else "The machine's default for every agent.", style = HudText.small.copy(color = Hud.overlay0))
        } else {
            MODEL_PHASES.forEach { p ->
                goal.resolvedModels[p]?.let { Text(Models.describe(p, it), style = HudText.small.copy(color = Hud.overlay0)) }
            }
        }
        if (editing) {
            GoalModelsEditor(draft, enabled = !busy) { draft = it }
            val problem = Models.checkAll(draft)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HudButton("Save models", {
                    editing = false
                    act("Saving models…", "Saved: new agents use them; running ones keep theirs.") { it.setGoalModels(goal.id, draft) }
                }, kind = HudButtonKind.SMALL, enabled = !busy && problem == null)
                HudButton("Cancel", { editing = false; draft = goal.models }, kind = HudButtonKind.SMALL)
            }
        } else if (!goal.closed && goal.state != "merged") {
            HudButton("Change models", { draft = goal.models; editing = true }, kind = HudButtonKind.SMALL, enabled = !busy)
        }
    }
}
