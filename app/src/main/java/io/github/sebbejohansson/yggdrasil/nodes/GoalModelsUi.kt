package io.github.sebbejohansson.yggdrasil.nodes

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import io.github.sebbejohansson.yggdrasil.ui.HudToggle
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
 * aliases ([catalog]) or a typed full id, and the Auto switch, on a raised
 * panel so it reads as opened from its button rather than part of the form.
 * Auto sits first: it is on by default and fills every phase left on
 * Default. Each phase's first chip is "Default" and says what an unpicked
 * phase will really run on; the picked chip is filled with a tick; "Other…"
 * opens a field for a full id. A bad value is named here (Models.check) so
 * it is caught before the request, as Sindri refuses it at creation and
 * never mid-run.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalModelsEditor(models: GoalModels, catalog: ModelCatalog = ModelCatalog.BUILT_IN, enabled: Boolean = true, onChange: (GoalModels) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth()
            .shadow(10.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .background(Hud.base2, shape)
            .border(1.dp, Hud.cyan.copy(alpha = 0.45f), shape)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AutoRow(models.auto, catalog, enabled) { onChange(models.copy(auto = it)) }
        MODEL_PHASES.forEach { phase ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hud.line))
            PhaseRow(phase, models, catalog, enabled, onChange)
        }
    }
}

@Composable
private fun AutoRow(on: Boolean, catalog: ModelCatalog, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier.fillMaxWidth()
            .background(if (on) Hud.cyan.copy(alpha = 0.08f) else Hud.field, shape)
            .border(1.dp, if (on) Hud.cyan.copy(alpha = 0.6f) else Hud.line, shape)
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!on) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Auto", style = HudText.body.copy(fontWeight = FontWeight.SemiBold, color = if (on) Hud.cyan else Hud.text))
            Text("For every phase left on Default: plan on ${catalog.autoPlan}, code on ${catalog.autoCode}, the other agents on ${catalog.autoOther}.",
                style = HudText.small.copy(color = Hud.overlay1))
        }
        HudToggle(on, { if (enabled) onChange(it) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhaseRow(phase: String, models: GoalModels, catalog: ModelCatalog, enabled: Boolean, onChange: (GoalModels) -> Unit) {
    val value = models[phase].orEmpty()
    val custom = value.isNotEmpty() && value !in catalog.aliases
    var typing by remember(phase) { mutableStateOf(custom) }
    val ifUnset = Models.effective(phase, models.with(phase, null), catalog)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(when (phase) { "plan" -> "Plan"; "code" -> "Code"; else -> "Everything else" },
                style = HudText.body.copy(fontWeight = FontWeight.SemiBold))
            Text(when (phase) {
                "plan" -> "Agents that read the code and write the plan"
                "code" -> "Agents that change the code"
                else -> "Checks, and any phase above left on Default"
            }, style = HudText.small.copy(color = Hud.overlay0))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val def = value.isEmpty() && !typing
            HudButton(if (def) "\u2713 Default \u00b7 ${ifUnset.model}" else "Default \u00b7 ${ifUnset.model}",
                { typing = false; onChange(models.with(phase, null)) },
                kind = if (def) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = enabled)
            catalog.aliases.forEach { a ->
                HudButton(if (value == a) "\u2713 $a" else a, { typing = false; onChange(models.with(phase, a)) },
                    kind = if (value == a) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = enabled)
            }
            val other = custom || typing
            HudButton(if (other) "\u2713 Other\u2026" else "Other\u2026", {
                typing = true
                if (!custom) onChange(models.with(phase, null))
            }, kind = if (other) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = enabled)
        }
        if (custom || typing) {
            HudTextField(value.takeIf { custom }.orEmpty(), { onChange(models.with(phase, it.trim().ifEmpty { null })) },
                placeholder = "A full model id, starting with claude-", maxLines = 1)
        }
        Text(
            buildAnnotatedString {
                val using = Models.effective(phase, models, catalog)
                append("Runs on ")
                withStyle(SpanStyle(color = Hud.cyan, fontWeight = FontWeight.SemiBold)) { append(using.model) }
                append(" \u00b7 ${using.why}")
            },
            style = HudText.small.copy(color = Hud.overlay0),
        )
        Models.check(phase, value, catalog.aliases)?.let { Text(it, style = HudText.small.copy(color = Hud.amber)) }
    }
}

/**
 * The Models button of the new-goal form: it names what the goal will run
 * on and opens the picker under it.
 */
@Composable
fun GoalModelsButton(models: GoalModels, catalog: ModelCatalog, open: Boolean, onToggle: () -> Unit) {
    val picked = MODEL_PHASES.mapNotNull { p -> models[p]?.let { "${if (p == "default") "other" else p} $it" } }
    val summary = (picked + listOfNotNull("Auto".takeIf { models.auto })).ifEmpty { listOf("Default") }.joinToString(" \u00b7 ")
    HudButton("Models: $summary ${if (open) "\u25b4" else "\u25be"}",
        onToggle, kind = if (open) HudButtonKind.SELECTED else HudButtonKind.SMALL)
}

/**
 * Auto for a new goal: on unless the last goal made from this phone turned it
 * off. Kept in the app's preferences, as the dashboard keeps it in its browser.
 */
class AutoModelChoice(context: Context) {
    private val prefs = context.getSharedPreferences("goal_models", Context.MODE_PRIVATE)
    var auto: Boolean
        get() = prefs.getBoolean("auto", true)
        set(v) = prefs.edit().putBoolean("auto", v).apply()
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
