package io.github.sebbejohansson.yggdrasil.nodes

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * One step of a session's trace: what happened, when, and how long it took
 * (a tool call: until its result came back; anything else: since the step
 * before). The shape the dashboard's trace view shares, so both read a session
 * the same way.
 */
data class TraceStep(
    val kind: Kind,
    /** Epoch millis, null when the transcript line had no timestamp. */
    val at: Long?,
    val tool: String?,
    val summary: String,
    val detail: String?,
    val error: Boolean,
    val durationMs: Long?,
    /** Output tokens of the assistant turn this step came from, when it said. */
    val tokens: Int? = null,
) {
    enum class Kind { PROMPT, TEXT, THINKING, TOOL }
}

/** A trace's totals, for the line above it. */
data class TraceSummary(val steps: Int, val tools: Int, val failed: Int, val spanMs: Long?, val outputTokens: Int)

/**
 * A Claude Code transcript (what Sindri's /v1/sessions/claude/{id}/transcript
 * sends) as a trace of steps, oldest first. Pure, so it is tested here.
 */
object Trace {
    private const val DETAIL_MAX = 4_000
    private const val SUMMARY_MAX = 160

    fun build(text: String): List<TraceStep> {
        val steps = mutableListOf<TraceStep>()
        // Index in [steps] of each tool call still waiting for its result.
        val open = mutableMapOf<String, Int>()
        var last: Long? = null
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            val e = runCatching { JSONObject(line) }.getOrNull() ?: continue
            val type = e.optString("type")
            if ((type != "user" && type != "assistant") || e.optBoolean("isMeta") || e.optBoolean("isSidechain")) continue
            val at = e.optString("timestamp").takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            val gap = if (at != null && last != null) (at - last).coerceAtLeast(0) else null
            val message = e.optJSONObject("message")
            val content = message?.opt("content")
            val tokens = message?.optJSONObject("usage")?.takeIf { it.has("output_tokens") }?.optInt("output_tokens")
            var firstOfTurn = true

            fun add(step: TraceStep) {
                steps += step.copy(tokens = if (firstOfTurn) tokens else null)
                firstOfTurn = false
            }

            if (type == "user") {
                if (content is String) {
                    Transcript.promptText(content)?.let { add(prompt(it, at, gap)) }
                } else {
                    for (b in (content as? JSONArray).objects()) when (b.optString("type")) {
                        "tool_result" -> {
                            val i = open.remove(b.optString("tool_use_id")) ?: continue
                            val call = steps[i]
                            val out = resultText(b.opt("content")).trim()
                            val failed = b.optBoolean("is_error")
                            steps[i] = call.copy(
                                error = failed,
                                durationMs = if (at != null && call.at != null) (at - call.at).coerceAtLeast(0) else null,
                                detail = listOfNotNull(call.detail, out.takeIf { it.isNotEmpty() }?.let { "→ " + clip(it, DETAIL_MAX) }).joinToString("\n\n").ifEmpty { null },
                            )
                        }
                        "text" -> Transcript.promptText(b.optString("text"))?.let { add(prompt(it, at, gap)) }
                    }
                }
            } else {
                for (b in (content as? JSONArray).objects()) when (b.optString("type")) {
                    "text" -> b.optString("text").trim().takeIf { it.isNotEmpty() }?.let {
                        add(TraceStep(TraceStep.Kind.TEXT, at, null, oneLine(it), if ('\n' in it || it.length > SUMMARY_MAX) clip(it, DETAIL_MAX) else null, false, gap))
                    }
                    "thinking" -> b.optString("thinking").trim().takeIf { it.isNotEmpty() }?.let {
                        add(TraceStep(TraceStep.Kind.THINKING, at, null, oneLine(it), clip(it, DETAIL_MAX), false, gap))
                    }
                    "tool_use" -> {
                        val id = b.optString("id").ifEmpty { null } ?: continue
                        val input = b.optJSONObject("input")
                        open[id] = steps.size
                        add(TraceStep(TraceStep.Kind.TOOL, at, b.optString("name").ifEmpty { "tool" }, clip(inputSummary(input), SUMMARY_MAX), input?.toString(2)?.let { clip(it, DETAIL_MAX) }, false, null))
                    }
                }
            }
            if (at != null) last = at
        }
        return steps
    }

    fun summarise(steps: List<TraceStep>): TraceSummary {
        val times = steps.mapNotNull { it.at }
        return TraceSummary(
            steps = steps.size,
            tools = steps.count { it.kind == TraceStep.Kind.TOOL },
            failed = steps.count { it.error },
            spanMs = if (times.size >= 2) times.max() - times.min() else null,
            outputTokens = steps.sumOf { it.tokens ?: 0 },
        )
    }

    /** "2.4s", "1m 05s", "1h 02m": short, for a step's duration. */
    fun duration(ms: Long): String = when {
        ms < 1_000 -> "${ms}ms"
        ms < 60_000 -> "%.1fs".format(ms / 1000.0)
        ms < 3_600_000 -> "${ms / 60_000}m %02ds".format((ms / 1000) % 60)
        else -> "${ms / 3_600_000}h %02dm".format((ms / 60_000) % 60)
    }

    private fun prompt(text: String, at: Long?, gap: Long?) =
        TraceStep(TraceStep.Kind.PROMPT, at, null, oneLine(text), if ('\n' in text || text.length > SUMMARY_MAX) clip(text, DETAIL_MAX) else null, false, gap)

    private fun inputSummary(input: JSONObject?): String {
        if (input == null) return ""
        for (key in listOf("command", "file_path", "path", "pattern", "url", "query", "description", "prompt", "skill")) {
            val v = input.opt(key)
            if (v is String && v.isNotBlank()) return oneLine(v)
        }
        return oneLine(input.toString())
    }

    private fun resultText(c: Any?): String = when (c) {
        is String -> c
        is JSONArray -> c.objects().filter { it.optString("type") == "text" }.joinToString("\n") { it.optString("text") }
        else -> ""
    }

    private fun oneLine(s: String) = clip(s.trim().replace(Regex("\\s+"), " "), SUMMARY_MAX)
    private fun clip(s: String, max: Int) = if (s.length > max) s.take(max - 1).trimEnd() + "…" else s
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
