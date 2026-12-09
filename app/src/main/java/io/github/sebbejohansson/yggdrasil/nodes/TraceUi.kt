package io.github.sebbejohansson.yggdrasil.nodes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.sebbejohansson.yggdrasil.ui.Hud
import io.github.sebbejohansson.yggdrasil.ui.HudButton
import io.github.sebbejohansson.yggdrasil.ui.HudButtonKind
import io.github.sebbejohansson.yggdrasil.ui.HudLabel
import io.github.sebbejohansson.yggdrasil.ui.HudText
import io.github.sebbejohansson.yggdrasil.ui.leftStripe
import kotlinx.coroutines.delay

/** The line above a trace: "14 steps · 5 tools · 1 failed · 2m 10s · 1.2k tokens out". */
fun traceLine(s: TraceSummary): String = buildList {
    add("${s.steps} steps")
    if (s.tools > 0) add("${s.tools} tools")
    if (s.failed > 0) add("${s.failed} failed")
    s.spanMs?.let { add(Trace.duration(it)) }
    if (s.outputTokens > 0) add(if (s.outputTokens >= 1000) "%.1fk tokens out".format(s.outputTokens / 1000.0) else "${s.outputTokens} tokens out")
}.joinToString(" · ")

private fun kindColor(s: TraceStep): Color = when {
    s.error -> Hud.yellow
    s.kind == TraceStep.Kind.PROMPT -> Hud.cyan
    s.kind == TraceStep.Kind.TOOL -> Hud.overlay0
    s.kind == TraceStep.Kind.THINKING -> Hud.overlay0
    else -> Hud.text
}

private fun kindName(s: TraceStep): String = when (s.kind) {
    TraceStep.Kind.PROMPT -> "prompt"
    TraceStep.Kind.TEXT -> "reply"
    TraceStep.Kind.THINKING -> "thinking"
    TraceStep.Kind.TOOL -> s.tool ?: "tool"
}

/**
 * The steps of a session in order, one row each: what it was, a summary, how
 * long it took; a tap opens the full text (a tool call's input and what came
 * back). Plays the part of opencode-vis's trace view, for a phone.
 */
@Composable
fun TraceList(steps: List<TraceStep>, modifier: Modifier = Modifier, startOpen: Set<Int> = emptySet()) {
    val summary = remember(steps) { Trace.summarise(steps) }
    val zone = remember { java.time.ZoneId.systemDefault() }
    val clock = remember { java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss") }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HudLabel(traceLine(summary))
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(steps) { i, s ->
                var open by rememberSaveable(i) { mutableStateOf(i in startOpen) }
                Column(
                    Modifier.fillMaxWidth().leftStripe(kindColor(s)).clickable(enabled = s.detail != null) { open = !open }.padding(start = 8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(kindName(s), style = HudText.meta.copy(color = kindColor(s)), maxLines = 1)
                        Box(Modifier.weight(1f))
                        s.durationMs?.let { Text(Trace.duration(it), style = HudText.meta.copy(color = if (s.kind == TraceStep.Kind.TOOL) Hud.subtext0 else Hud.overlay0)) }
                        s.at?.let { Text(java.time.Instant.ofEpochMilli(it).atZone(zone).format(clock), style = HudText.meta.copy(color = Hud.overlay0)) }
                    }
                    Text(
                        (if (s.error) "failed · " else "") + s.summary,
                        style = HudText.small.copy(color = Hud.text),
                        maxLines = if (open) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (open) s.detail?.let { Text(it, style = HudText.meta.copy(color = Hud.overlay2), modifier = Modifier.padding(top = 2.dp)) }
                    s.tokens?.let { if (open) Text("$it tokens out", style = HudText.meta.copy(color = Hud.overlay0)) }
                }
            }
        }
    }
}

/**
 * A session's trace on its own, following along while open (`since` keeps an
 * idle one to a few bytes): used where there is no reader to switch, the Ask
 * tab. [fetch] gives the end of the transcript or unchanged since [since].
 */
@Composable
fun TraceDialog(title: String, subtitle: String, fetch: suspend (since: String?) -> RemoteTranscript, onDismiss: () -> Unit) {
    var steps by remember { mutableStateOf<List<TraceStep>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        var since: String? = null
        while (true) {
            runCatching { fetch(since) }
                .onSuccess { t ->
                    if (!t.unchanged) { steps = Trace.build(t.text); since = t.stamp }
                    error = null
                }
                .onFailure { if (Transcript.notYet(it.message)) { steps = emptyList(); error = null } else error = it.message ?: "could not read it" }
            loaded = true
            delay(3_000)
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().imePadding().padding(horizontal = 8.dp, vertical = 20.dp).background(Hud.base).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = HudText.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    HudLabel(subtitle)
                }
                HudButton("Close", onDismiss, kind = HudButtonKind.SMALL)
            }
            error?.let { HudLabel(it, color = Hud.amber) }
            if (loaded && steps.isEmpty() && error == null) Text("No trace yet.", style = HudText.small.copy(color = Hud.overlay0))
            TraceList(steps, Modifier.weight(1f))
        }
    }
}
