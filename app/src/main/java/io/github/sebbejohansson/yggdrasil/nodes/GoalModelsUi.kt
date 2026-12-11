package io.github.sebbejohansson.yggdrasil.nodes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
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
 * Picks a model per phase (plan, code, other agents) from the machine's
 * aliases ([catalog]) or a typed full id, and the Auto switch. Each phase is
 * a panel: the first chip is always "Default" and says what an unpicked
 * phase will really run on, the picked chip is filled with a tick, and a
 * "Using" line names the model and what decided it. A bad value is named
 * here (Models.check) so it is caught before the request, as Sindri refuses
 * it at creation and never mid-run.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalModelsEditor(models: GoalModels, catalog: ModelCatalog = ModelCatalog.BUILT_IN, enabled: Boolean = true, onChange: (GoalModels) -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MODEL_PHASES.forEach { phase ->
            val value = models[phase].orEmpty()
            val using = Models.effective(phase, models, catalog)
            val ifUnset = Models.effective(phase, models.with(phase, null), catalog)
            Column(
                Modifier.fillMaxWidth().background(Hud.field, shape).border(1.dp, Hud.line, shape).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HudLabel(when (phase) {
                    "plan" -> "Plan model"
                    "code" -> "Code model"
                    else -> "Other agents (checks)"
                }, color = Hud.overlay2)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HudButton(if (value.isEmpty()) "\u2713 Default \u00b7 ${ifUnset.model}" else "Default \u00b7 ${ifUnset.model}",
                        { onChange(models.with(phase, null)) },
                        kind = if (value.isEmpty()) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = enabled)
                    catalog.aliases.forEach { a ->
                        HudButton(if (value == a) "\u2713 $a" else a, { onChange(models.with(phase, a)) },
                            kind = if (value == a) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = enabled)
                    }
                }
                Text(
                    buildAnnotatedString {
                        append("Using ")
                        withStyle(SpanStyle(color = Hud.cyan, fontWeight = FontWeight.SemiBold)) { append(using.model) }
                        append(" \u00b7 ${using.why}")
                    },
                    style = HudText.small.copy(color = Hud.overlay0),
                )
                HudTextField(value.takeIf { it !in catalog.aliases }.orEmpty(), { onChange(models.with(phase, it.trim().ifEmpty { null })) },
                    placeholder = "Or a full model id, starting with claude-", maxLines = 1)
                Models.check(phase, value, catalog.aliases)?.let { Text(it, style = HudText.small.copy(color = Hud.amber)) }
            }
        }
        Column(
            Modifier.fillMaxWidth().background(Hud.field, shape).border(1.dp, Hud.line, shape).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HudButton(if (models.auto) "\u2713 Auto: on" else "Auto: off",
                { onChange(models.copy(auto = !models.auto)) },
                kind = if (models.auto) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = enabled)
            Text("Fills every phase you leave on Default: plan and code run on ${catalog.autoWork}, the other agents on ${catalog.autoOther}.",
                style = HudText.small.copy(color = Hud.overlay0))
        }
    }
}

/** A goal's models in its dialog: what each phase resolved to and why, and Change to edit and save them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalModelsCard(goal: MachineGoal, busy: Boolean, catalog: ModelCatalog, act: (String, String, (MachineClient) -> Unit) -> Unit) {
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
            GoalModelsEditor(draft, catalog, enabled = !busy) { draft = it }
            val problem = Models.checkAll(draft, catalog.aliases)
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
