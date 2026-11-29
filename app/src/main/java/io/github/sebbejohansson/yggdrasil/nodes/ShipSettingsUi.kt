package io.github.sebbejohansson.yggdrasil.nodes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.sebbejohansson.yggdrasil.saga.CodeViewModel
import io.github.sebbejohansson.yggdrasil.saga.DeviceSessions
import io.github.sebbejohansson.yggdrasil.ui.Hud
import io.github.sebbejohansson.yggdrasil.ui.HudButton
import io.github.sebbejohansson.yggdrasil.ui.HudButtonKind
import io.github.sebbejohansson.yggdrasil.ui.HudFonts
import io.github.sebbejohansson.yggdrasil.ui.HudLabel
import io.github.sebbejohansson.yggdrasil.ui.HudText
import io.github.sebbejohansson.yggdrasil.ui.HudToggle
import io.github.sebbejohansson.yggdrasil.ui.leftStripe
import kotlinx.coroutines.launch

/**
 * How a machine reached directly ships goals (Sindri's /v1/settings/ship):
 * fix rounds per pull request, whether the night shift's goals ship on their
 * own, when Claude's own /ship is used, and the probe saying whether it would
 * be used now and why not. Read once when shown, and again on Edit; left out
 * for a Yggdrasil from before shipping.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MachineShipSettings(d: DeviceSessions, vm: CodeViewModel) {
    val scope = rememberCoroutineScope()
    var setup by remember(d.device) { mutableStateOf<ShipSetup?>(null) }
    var unsupported by remember(d.device) { mutableStateOf(false) }
    var open by remember(d.device) { mutableStateOf(false) }
    var note by remember(d.device) { mutableStateOf<String?>(null) }
    var busy by remember(d.device) { mutableStateOf(false) }

    LaunchedEffect(d.device, open) {
        vm.onMachine(d.device) { it.shipSettings() }
            .onSuccess { setup = it; unsupported = false }
            .onFailure { if (Ships.unsupported(it.message)) unsupported = true }
    }
    if (unsupported) return
    val now = setup ?: return
    val s = now.settings

    fun change(new: ShipSettings) {
        val patch = Ships.patch(s, new)
        if (patch.length() == 0) return
        busy = true
        note = "Saving…"
        scope.launch {
            vm.onMachine(d.device) { it.setShipSettings(patch) }
                .onSuccess { setup = it; note = null }
                .onFailure { note = it.message ?: "it did not save" }
            busy = false
        }
    }

    Column(Modifier.fillMaxWidth().leftStripe(if (now.probe.use) Hud.cyan else Hud.overlay0).padding(start = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HudLabel("Shipping")
        Text(Ships.summary(s), style = HudText.meta.copy(color = Hud.overlay2))
        Text(Ships.probeLine(now.probe), style = HudText.meta.copy(color = if (now.probe.use) Hud.cyan else Hud.overlay2))
        note?.let { Text(it, style = HudText.meta.copy(color = if (busy) Hud.cyan else Hud.amber)) }
        HudButton(if (open) "Done" else "Edit", { open = !open }, kind = HudButtonKind.SMALL)
        if (!open) return@Column

        Text("Fixes a pull request gets before it needs you", style = HudText.small.copy(color = Hud.text))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HudButton("−", { change(s.copy(maxRounds = Ships.rounds(s.maxRounds - 1))) }, kind = HudButtonKind.SMALL, enabled = !busy && s.maxRounds > 0)
            Text("${s.maxRounds}", style = HudText.body.copy(color = Hud.text))
            HudButton("+", { change(s.copy(maxRounds = Ships.rounds(s.maxRounds + 1))) }, kind = HudButtonKind.SMALL, enabled = !busy && s.maxRounds < 10)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ship the night shift's goals once their parts are done", style = HudText.small.copy(color = Hud.text), modifier = Modifier.weight(1f))
            HudToggle(s.night, { if (!busy) change(s.copy(night = it)) })
        }

        Text("Claude's own /ship watches a Claude part's pull request", style = HudText.small.copy(color = Hud.text))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Ships.NATIVE.forEach { mode ->
                HudButton(Ships.NATIVE_LABEL[mode] ?: mode, { change(s.copy(native = mode)) },
                    kind = if (mode == s.native) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = !busy)
            }
        }
        if (s.native != "off") {
            Text("Its pane's permission mode", style = HudText.small.copy(color = Hud.text))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Ships.PERMISSION_MODES.forEach { mode ->
                    HudButton(mode, { change(s.copy(nativePermissionMode = mode)) },
                        kind = if (mode == s.nativePermissionMode) HudButtonKind.SELECTED else HudButtonKind.SMALL, enabled = !busy)
                }
            }
            // Forgetting a version lets auto try it again; that is all the phone edits of the lists.
            Versions("Known to work", s.nativeVersions, busy) { v -> change(s.copy(nativeVersions = s.nativeVersions - v)) }
            Versions("Refused to start", s.nativeBroken, busy) { v -> change(s.copy(nativeBroken = s.nativeBroken - v)) }
        }
    }
}

@Composable
private fun Versions(title: String, versions: List<String>, busy: Boolean, onForget: (String) -> Unit) {
    if (versions.isEmpty()) return
    Text(title, style = HudText.meta)
    versions.forEach { v ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(v, style = HudText.meta.copy(fontFamily = HudFonts.mono, color = Hud.text), modifier = Modifier.weight(1f))
            HudButton("Forget", { onForget(v) }, kind = HudButtonKind.SMALL, enabled = !busy)
        }
    }
}

/**
 * Whether a machine reached directly checks finished goals in a fresh agent
 * before they ship (Sindri's /v1/settings/verify), and how many failed checks
 * go back to the parts before the goal needs you. A sibling of the Shipping
 * card, as Sindri keeps the two settings apart; left out for a Yggdrasil from
 * before checks (404).
 */
@Composable
fun MachineVerifySettings(d: DeviceSessions, vm: CodeViewModel) {
    val scope = rememberCoroutineScope()
    var settings by remember(d.device) { mutableStateOf<VerifySettings?>(null) }
    var unsupported by remember(d.device) { mutableStateOf(false) }
    var open by remember(d.device) { mutableStateOf(false) }
    var note by remember(d.device) { mutableStateOf<String?>(null) }
    var busy by remember(d.device) { mutableStateOf(false) }

    LaunchedEffect(d.device, open) {
        vm.onMachine(d.device) { it.verifySettings() }
            .onSuccess { settings = it; unsupported = false }
            .onFailure { if (Ships.unsupported(it.message)) unsupported = true }
    }
    if (unsupported) return
    val s = settings ?: return

    fun change(new: VerifySettings) {
        val patch = Checks.patch(s, new)
        if (patch.length() == 0) return
        busy = true
        note = "Saving…"
        scope.launch {
            vm.onMachine(d.device) { it.setVerifySettings(patch) }
                .onSuccess { settings = it; note = null }
                .onFailure { note = it.message ?: "it did not save" }
            busy = false
        }
    }

    Column(Modifier.fillMaxWidth().leftStripe(if (s.on) Hud.cyan else Hud.overlay0).padding(start = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HudLabel("Goal check")
        Text(Checks.settingsSummary(s), style = HudText.meta.copy(color = Hud.overlay2))
        note?.let { Text(it, style = HudText.meta.copy(color = if (busy) Hud.cyan else Hud.amber)) }
        HudButton(if (open) "Done" else "Edit", { open = !open }, kind = HudButtonKind.SMALL)
        if (!open) return@Column

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Check finished goals in a fresh agent before they ship", style = HudText.small.copy(color = Hud.text), modifier = Modifier.weight(1f))
            HudToggle(s.on, { if (!busy) change(s.copy(on = it)) })
        }
        if (s.on) {
            Text("Failed checks sent back to the parts before it needs you", style = HudText.small.copy(color = Hud.text))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton("−", { change(s.copy(maxRounds = Checks.rounds(s.maxRounds - 1))) }, kind = HudButtonKind.SMALL, enabled = !busy && s.maxRounds > 0)
                Text("${s.maxRounds}", style = HudText.body.copy(color = Hud.text))
                HudButton("+", { change(s.copy(maxRounds = Checks.rounds(s.maxRounds + 1))) }, kind = HudButtonKind.SMALL, enabled = !busy && s.maxRounds < 10)
            }
        }
    }
}
