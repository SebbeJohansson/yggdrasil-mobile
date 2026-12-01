package io.github.sebbejohansson.yggdrasil.nodes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.sebbejohansson.yggdrasil.saga.CodeViewModel
import io.github.sebbejohansson.yggdrasil.saga.DeviceSessions
import io.github.sebbejohansson.yggdrasil.ui.Hud
import io.github.sebbejohansson.yggdrasil.ui.HudButton
import io.github.sebbejohansson.yggdrasil.ui.HudButtonKind
import io.github.sebbejohansson.yggdrasil.ui.HudFonts
import io.github.sebbejohansson.yggdrasil.ui.HudLabel
import io.github.sebbejohansson.yggdrasil.ui.HudText
import io.github.sebbejohansson.yggdrasil.ui.leftStripe
import kotlinx.coroutines.delay

/** How often an open goal's usage is read again: it moves by agent turns, not by seconds. */
private const val USAGE_READ_MS = 30_000L

/**
 * What a goal used, from its machine's Sindri (GET /v1/usage?goal=): the
 * total, Claude and Copilot apart, each part's agent, each feature that
 * asked, input, output and cache, and the models. Left out on a Sindri
 * without the ledger, or while it does not answer.
 */
@Composable
fun GoalUsageCard(d: DeviceSessions, goal: MachineGoal, vm: CodeViewModel) {
    var report by remember(goal.id) { mutableStateOf<UsageReport?>(null) }
    LaunchedEffect(d.device, goal.id) {
        while (true) {
            vm.onMachine(d.device) { it.usage(goal = goal.id) }.onSuccess { report = it }
            delay(USAGE_READ_MS)
        }
    }
    val r = report ?: return
    Column(Modifier.fillMaxWidth().leftStripe(Hud.mauve).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HudLabel("Usage", color = Hud.mauve)
        UsageBreakdown(r, partName = { id -> goal.parts.firstOrNull { it.agent == id }?.let { p -> p.repo ?: p.label } ?: id })
    }
}

/**
 * A usage report in rows: the total with its cache, then Claude and Copilot,
 * each part (by [partName], from an agent id), each feature, each model.
 * A list with nothing in it is left out.
 */
@Composable
fun UsageBreakdown(r: UsageReport, partName: (String) -> String = { it }) {
    if (r.total.calls == 0) {
        Text("Nothing used yet.", style = HudText.meta)
        return
    }
    Text(Usage.line(r.total), style = HudText.small.copy(color = Hud.text))
    Usage.cacheLine(r.total)?.let { Text(it, style = HudText.meta) }
    UsageRows("Developing and checks", r.byPurpose, Usage::purposeLabel, showEmpty = true)
    UsageRows("Claude and Copilot", r.byEngine, name = { it.replaceFirstChar { c -> c.uppercase() } })
    UsageRows("By part", r.byAgent, partName)
    UsageRows("By feature", r.byCaller, Usage::callerLabel)
    UsageRows("Models", r.byModel, name = { it.ifEmpty { "not said" } })
}

@Composable
private fun UsageRows(title: String, rows: List<UsageTotal>, name: (String) -> String, showEmpty: Boolean = false) {
    val shown = if (showEmpty) rows else rows.filter { it.calls > 0 }
    if (shown.isEmpty()) return
    Text(title, style = HudText.meta.copy(color = Hud.cyan), modifier = Modifier.padding(top = 4.dp))
    shown.forEach { t ->
        Column {
            Text(name(t.key), style = HudText.meta.copy(color = Hud.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Usage.line(t) + (Usage.cacheLine(t)?.let { " · $it" } ?: ""), style = HudText.meta.copy(fontFamily = HudFonts.mono))
        }
    }
}

/** A usage report on its own, opened from the Ask tab's usage line. */
@Composable
fun UsageDialog(title: String, source: String, r: UsageReport, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().background(Hud.base).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = HudText.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    HudLabel(source)
                }
                HudButton("Close", onDismiss, kind = HudButtonKind.SMALL)
            }
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                UsageBreakdown(r)
            }
        }
    }
}
