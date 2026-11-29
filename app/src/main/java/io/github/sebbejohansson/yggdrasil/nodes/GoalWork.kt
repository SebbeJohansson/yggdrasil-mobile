package io.github.sebbejohansson.yggdrasil.nodes

import org.json.JSONArray
import org.json.JSONObject

/**
 * One goal part's agent on a machine, as Sindri's GET /v1/agents/{id} gives
 * it: what it is doing, what it last said, and what it waits on you for (a
 * tool to allow, or questions from AskUserQuestion), answered with POST
 * /v1/agents/{id}/permissions/{requestId}.
 */
data class AgentQuestion(val question: String, val header: String?, val multiSelect: Boolean, val options: List<String>)

data class AgentPending(
    val requestId: String,
    val toolName: String,
    val summary: String,
    /** An AskUserQuestion's questions; empty for a tool to allow or deny. */
    val questions: List<AgentQuestion>,
) {
    val isQuestion: Boolean get() = questions.isNotEmpty()
}

data class AgentDetail(
    val id: String,
    /** starting, working, needs-approval, waiting, done, failed or aborted. */
    val status: String,
    val tool: String?,
    val lastText: String?,
    val result: String?,
    val pending: List<AgentPending>,
    /** Its last turn ended on a question for you. */
    val asksYou: Boolean,
    val lastError: String?,
    val remoteUrl: String?,
    val usageLimited: Boolean,
    /** A Copilot agent's AI credits so far; null for a Claude agent, or a Sindri that doesn't say. */
    val copilotCredits: Double? = null,
) {
    /** Busy now: a reply waits for the turn (sent with queue). */
    val working: Boolean get() = status == "working" || status == "starting"
}

/** A part's branch as Sindri reviews it (GET /v1/agents/{id}/review). */
data class ReviewFile(val path: String, val added: Int?, val removed: Int?)

data class ReviewCommit(val hash: String, val subject: String)

/**
 * A picture the part's screenshot agent took of the branch's changes. Read
 * from GET /v1/agents/{id}/screenshots/{name} with the machine's token; a
 * pair shares [view], the before one being `<view>.before.png`.
 */
data class ReviewShot(val name: String, val url: String, val view: String, val before: Boolean)

/** One view's pair, either side possibly missing: the review draws one row per view. */
data class ShotRow(val view: String, val before: ReviewShot?, val after: ReviewShot?)

/** The test run Sindri made itself on the branch: running, passed or failed. */
data class ReviewTests(
    val status: String,
    val command: String,
    val head: String,
    /** False when the branch has moved since the run. */
    val current: Boolean,
    val exitCode: Int?,
)

/** Why the goal check would refuse a merge now; [canForce] when `force` gets past it. */
data class ReviewHold(val reason: String, val canForce: Boolean)

data class GoalReview(
    val branch: String,
    val base: String,
    val merged: Boolean,
    val conflicts: List<String>,
    val commits: List<ReviewCommit>,
    val files: List<ReviewFile>,
    val diff: String,
    val diffTruncated: Boolean,
    val uncommitted: List<String>,
    /** Before/after pictures; empty when no screenshot agent ran, or on a Sindri without them. */
    val screenshots: List<ReviewShot> = emptyList(),
    // All of these are missing on an older Sindri.
    /** The branch's tip; null once the branch is gone. */
    val head: String? = null,
    /** How many commits of the base the branch lacks. */
    val behind: Int = 0,
    /** The goal's title, else the agent's task. */
    val asked: String? = null,
    /** The agent's last message; null while it works. */
    val report: String? = null,
    /** Its "Not done:" lines. */
    val notDone: List<String> = emptyList(),
    val tests: ReviewTests? = null,
    val held: ReviewHold? = null,
    /** Files whose diff is left out, by path: "generated" or "too long". */
    val omitted: Map<String, String> = emptyMap(),
) {
    /** Tests or the goal check still run, so reading again will say more. */
    val settling: Boolean get() = tests?.status == "running" || held?.canForce == false

    /** Something to merge: commits not merged yet, and nothing in the way. */
    val mergeable: Boolean get() = !merged && commits.isNotEmpty() && conflicts.isEmpty()
}

object GoalWork {
    fun parseAgent(json: String): AgentDetail {
        val o = JSONObject(json)
        return AgentDetail(
            id = o.optString("id"),
            status = o.str("status") ?: "",
            tool = o.str("tool"),
            lastText = o.str("lastText"),
            result = o.str("result"),
            pending = o.optJSONArray("pending").objects().mapNotNull { p ->
                val id = p.str("requestId") ?: return@mapNotNull null
                AgentPending(
                    requestId = id,
                    toolName = p.str("toolName") ?: "",
                    summary = p.str("summary") ?: "",
                    questions = p.optJSONArray("questions").objects().mapNotNull { q ->
                        val text = q.str("question") ?: return@mapNotNull null
                        AgentQuestion(text, q.str("header"), q.optBoolean("multiSelect"),
                            q.optJSONArray("options").objects().mapNotNull { it.str("label") })
                    },
                )
            },
            asksYou = o.optBoolean("asksYou"),
            lastError = o.str("lastError"),
            remoteUrl = o.str("remoteUrl"),
            usageLimited = o.optBoolean("usageLimited"),
            copilotCredits = if (o.has("copilotCredits") && !o.isNull("copilotCredits")) o.optDouble("copilotCredits").takeIf { !it.isNaN() } else null,
        )
    }

    fun parseReview(json: String): GoalReview {
        val o = JSONObject(json)
        return GoalReview(
            branch = o.str("branch") ?: "",
            base = o.str("base") ?: "",
            merged = o.optBoolean("merged"),
            conflicts = o.optJSONArray("conflicts").strings(),
            commits = o.optJSONArray("commits").objects().mapNotNull { c ->
                ReviewCommit(c.str("hash")?.take(7) ?: return@mapNotNull null, c.str("subject") ?: "")
            },
            files = o.optJSONArray("files").objects().mapNotNull { f ->
                ReviewFile(f.str("path") ?: return@mapNotNull null,
                    f.optInt("added", -1).takeIf { it >= 0 && !f.isNull("added") }, f.optInt("removed", -1).takeIf { it >= 0 && !f.isNull("removed") })
            },
            diff = o.str("diff") ?: "",
            diffTruncated = o.optBoolean("diffTruncated"),
            uncommitted = o.optJSONArray("uncommitted").strings(),
            screenshots = o.optJSONArray("screenshots").objects().mapNotNull(::parseShot),
            head = o.str("head"),
            behind = o.optInt("behind"),
            asked = o.str("asked"),
            report = o.str("report"),
            notDone = o.optJSONArray("notDone").strings(),
            tests = o.optJSONObject("tests")?.let { t ->
                ReviewTests(t.str("status") ?: return@let null, t.str("command") ?: "tests", t.str("head") ?: "",
                    t.optBoolean("current", true), if (t.has("exitCode") && !t.isNull("exitCode")) t.optInt("exitCode") else null)
            },
            held = o.optJSONObject("held")?.let { h -> h.str("reason")?.let { ReviewHold(it, h.optBoolean("canForce")) } },
            omitted = o.optJSONArray("omitted").objects().mapNotNull { f -> f.str("path")?.let { it to (f.str("why") ?: "") } }.toMap(),
        )
    }

    // Sindri's own names (sindri/files.go): `<view>.before.<ext>` and `<view>.<ext>`.
    private val BEFORE = Regex("""\.before\.[a-z]+$""", RegexOption.IGNORE_CASE)
    private val EXTENSION = Regex("""\.[a-z]+$""", RegexOption.IGNORE_CASE)

    /**
     * One screenshot; a missing view or before is worked out from the name
     * as Sindri does, so an older or newer Sindri still pairs them. No name,
     * nothing to fetch: left out.
     */
    private fun parseShot(o: JSONObject): ReviewShot? {
        val name = o.str("name") ?: return null
        val before = if (o.has("before") && !o.isNull("before")) o.optBoolean("before") else BEFORE.containsMatchIn(name)
        val view = o.str("view") ?: name.replace(BEFORE, "").replace(EXTENSION, "").ifEmpty { name }
        return ReviewShot(name, o.str("url") ?: "", view, before)
    }

    /**
     * The pictures as rows, one per view sorted by it (case aside), each with
     * its before and after if there is one. Two of one side (a .png and a
     * .jpg of the same view) keep the first, as the list came.
     */
    fun shotRows(shots: List<ReviewShot>): List<ShotRow> =
        shots.groupBy { it.view }
            .map { (view, same) -> ShotRow(view, same.firstOrNull { it.before }, same.firstOrNull { !it.before }) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, ShotRow::view).thenBy(ShotRow::view))

    /** The test run in a line, saying when it was on an older commit. */
    fun testsLine(t: ReviewTests): String {
        val how = when (t.status) {
            "passed" -> "Tests passed"
            "failed" -> "Tests failed" + (t.exitCode?.let { " (exit $it)" } ?: "")
            "running" -> "Tests running"
            else -> "Tests ${t.status}"
        }
        val stale = if (t.current) "" else " · on ${t.head.take(7)}, the branch has moved since"
        return "$how: ${t.command}$stale"
    }

    /** Why a file's diff is not in the review. */
    fun omittedWhy(why: String): String = when (why) {
        "generated" -> "Diff left out: generated file."
        else -> "Diff left out: too long for a review. Read it on the desktop."
    }

    /** The review's size in a line: "3 files · +120 −30". */
    fun totals(files: List<ReviewFile>): String =
        "${files.size} file${if (files.size == 1) "" else "s"} · +${files.sumOf { it.added ?: 0 }} −${files.sumOf { it.removed ?: 0 }}"

    /**
     * The diff cut per file, by the path after the change, so a phone can open
     * one file at a time instead of scrolling past all the others. A file the
     * truncated diff never reached has no entry.
     */
    fun fileDiffs(diff: String): Map<String, List<String>> {
        val out = linkedMapOf<String, MutableList<String>>()
        var current: MutableList<String>? = null
        for (line in diff.removeSuffix("\n").lines()) {
            if (line.startsWith("diff --git ")) {
                current = out.getOrPut(line.substringAfterLast(" b/").removeSuffix("\"")) { mutableListOf() }
            }
            current?.add(line)
        }
        return out
    }

    /**
     * A file's diff without git's header (diff --git, index, ---, +++), which
     * only repeats the path above it. What else the header says (a rename, a
     * mode, "Binary files differ") stays.
     */
    fun body(lines: List<String>): List<String> {
        val first = lines.indexOfFirst { it.startsWith("@@") }.let { if (it < 0) lines.size else it }
        val header = listOf("diff --git ", "index ", "--- ", "+++ ")
        return lines.take(first).filterNot { line -> header.any(line::startsWith) } + lines.drop(first)
    }

    /**
     * A listed file's path in the diff's terms: git's numstat writes a rename as
     * "old => new" or "dir/{old => new}/name".
     */
    fun newPath(path: String): String {
        if (" => " !in path) return path
        val braces = Regex("""\{[^{}]* => ([^{}]*)\}""")
        return if (braces.containsMatchIn(path)) braces.replace(path) { it.groupValues[1] }.replace("//", "/")
        else path.substringAfter(" => ")
    }

    /**
     * Whether Sindri refused a merge only because the goal's check has not
     * passed on this commit, which Merge anyway (force) skips. Its refusal says
     * so, as the widget reads it; a check still running does not offer it.
     */
    fun mergeHeldByCheck(reason: String): Boolean = "merge anyway" in reason

    /** "+12 −3", or "binary". */
    fun fileChange(f: ReviewFile): String =
        if (f.added == null && f.removed == null) "binary" else "+${f.added ?: 0} −${f.removed ?: 0}"

    /**
     * The answers to send for a question: by question text, as Sindri takes
     * them; a multi-select's picks joined with ", ". Null while one is unanswered.
     */
    fun answers(questions: List<AgentQuestion>, picked: Map<String, Set<String>>, typed: Map<String, String>): Map<String, String>? {
        val out = linkedMapOf<String, String>()
        for (q in questions) {
            val text = typed[q.question]?.trim()?.ifEmpty { null } ?: picked[q.question]?.takeIf { it.isNotEmpty() }?.let { set ->
                q.options.filter { it in set }.joinToString(", ")
            } ?: return null
            out[q.question] = text
        }
        return out
    }

    /** A diff line's kind, to colour it: added, removed, a hunk or file header, or context. */
    fun lineKind(line: String): Char = when {
        line.startsWith("+++") || line.startsWith("---") || line.startsWith("diff ") || line.startsWith("index ") -> 'f'
        line.startsWith("@@") -> 'h'
        line.startsWith("+") -> '+'
        line.startsWith("-") -> '-'
        else -> ' '
    }

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) (opt(k) as? String)?.ifEmpty { null } else null
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).ifEmpty { null } }
}
