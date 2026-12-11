package io.github.sebbejohansson.yggdrasil.nodes

import org.json.JSONArray
import org.json.JSONObject

/**
 * A machine's goals (Sindri's GET /v1/goals): long-running work across its
 * repos, as the desktop widget's Goals page shows them. The phone lists them,
 * opens one (GoalDialog) to answer its agents, reply, review and merge each
 * part's branch, restart a part, close or reopen it, and ship it (Ships);
 * races stay on the desktop. Its context files (pictures and any other file,
 * Sindri's /v1/goals/{id}/images) are listed there and attached from the
 * new-goal form.
 */
data class GoalFile(
    val id: Long,
    val name: String,
    val mediaType: String,
    /** design, current or context. */
    val kind: String,
    val bytes: Long,
) {
    val isPicture: Boolean get() = mediaType.startsWith("image/")
}

data class GoalPart(
    val repo: String?,
    val agent: String,
    val status: String,
    val label: String?,
    /** The part's branch; null before it has one. */
    val branch: String? = null,
    val merged: Boolean = false,
    /** The agent's last words when its turn ended. */
    val result: String? = null,
    val lastActivity: Long = 0,
    /** Sindri's task id: a restarted part has a newer one. */
    val taskId: Long = 0,
    /** plan while a planning agent runs (no branch yet), code otherwise; an older Sindri says nothing, which is code. */
    val kind: String = "code",
)

data class MachineGoal(
    val id: Long,
    val title: String,
    val repos: List<String>,
    /** draft, running, verifying (parts done, a fresh agent checks it), needs-you, done, merged or closed. */
    val state: String,
    /** What to do next: start, resume, answer, review, pick, approve (a ship waits for you) or none. */
    val nextAction: String,
    val nextText: String,
    val parts: List<GoalPart>,
    /** Closed without merging it all; reopen brings it back. */
    val closed: Boolean = false,
    /** Which part the next step is about, when one is. */
    val nextAgent: String? = null,
    /** Its ship, once Ship was pressed (or the night shift shipped it); null before. */
    val ship: GoalShip? = null,
    /** Its fresh check (Checks), shown while its parts are done and checking is on; null otherwise. */
    val check: GoalCheck? = null,
    /** The model chosen per phase and Auto; empty when none was. */
    val models: GoalModels = GoalModels(),
    /** What each phase resolved to and by which rule (Sindri's resolvedModels); empty from an older Sindri. */
    val resolvedModels: Map<String, ResolvedModel> = emptyMap(),
    /** Its context files, pictures and others, oldest first; empty from an older Sindri. */
    val files: List<GoalFile> = emptyList(),
) {
    /** A draft that names its projects can be started from here. */
    val startable: Boolean get() = state == "draft" && repos.isNotEmpty()
    val resumable: Boolean get() = nextAction == "resume"
}

/**
 * Something that could become a goal (Sindri's GET /v1/goals/candidates): an
 * open TODO line, a Linear issue or a GitHub issue of a project there.
 */
data class GoalCandidate(
    /** Ready for POST /v1/goals: todo:<repo>:<line>, linear:<ID> or github:<owner>/<repo>#<n>. */
    val source: String,
    val title: String,
    val context: String,
    /** A TODO line and a GitHub issue come with their project; a Linear issue with none. */
    val repos: List<String>,
    val url: String?,
    /** The goal that already has this source. */
    val goal: Long?,
    val labels: List<String>,
)

object Goals {
    /** Where candidates come from, as the desktop's import: TODO, Linear and GitHub. */
    val SOURCES = listOf("todo" to "TODO", "linear" to "Linear", "github" to "GitHub")

    /** Whose issues: yours (Sindri's default), nobody's or everyone's. */
    val ASSIGNEES = listOf("mine" to "Mine", "unassigned" to "Unassigned", "all" to "Everyone's")

    /**
     * Whose issues a source lists first: everyone's on GitHub, where issues in
     * your own repos are seldom assigned (Mine listed nothing), yours in Linear,
     * where everyone's is the whole workspace.
     */
    fun defaultAssignee(source: String): String = if (source == "github") "all" else "mine"

    fun parseCandidates(json: String): List<GoalCandidate> = JSONObject(json).optJSONArray("candidates").objects().mapNotNull { c ->
        val source = c.str("source") ?: return@mapNotNull null
        val title = c.str("title")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
        GoalCandidate(source, title.take(200), c.str("context") ?: "", c.optJSONArray("repos").strings(), c.str("url"),
            c.optLong("goal").takeIf { c.has("goal") && !c.isNull("goal") && it > 0 }, c.optJSONArray("labels").strings())
    }

    /** A short tag for where a candidate is from: app#7 for a GitHub issue, AI-3 for a Linear one, the file of a docs plan line. */
    fun candidateTag(source: String): String? = when {
        source.startsWith("github:") -> source.substringAfter('/').ifEmpty { null }
        source.startsWith("linear:") -> source.removePrefix("linear:").ifEmpty { null }
        else -> Regex("""^todo:[^:]+:([^\s:]+\.md):""", RegexOption.IGNORE_CASE).find(source)?.groupValues?.get(1)
    }

    /** TODO reads one project, so it needs one; Linear and GitHub take one or none. */
    fun canList(from: String, project: String?): Boolean = from != "todo" || project != null

    /** A machine's goals that could not be read, in a line: not the same as having none. */
    fun notRead(machine: String, error: String): String = "Couldn't read the goals on $machine: ${error.take(200)}"

    /** The repos of the goal made from [c]: its own, else the ones picked. */
    fun importRepos(c: GoalCandidate, picked: List<String>): List<String> = c.repos.ifEmpty { picked }

    /** The states shown, in the order to act on them; merged and closed goals are done with. */
    /** A goal being checked is still moving: nothing waits on you, so it sorts with the running ones. */
    val ORDER = listOf("needs-you", "running", "verifying", "done", "draft")

    val LABEL = mapOf("needs-you" to "Needs you", "running" to "Moving", "verifying" to "Moving: checking", "done" to "Ready to review", "draft" to "Draft")

    fun parse(json: String): List<MachineGoal> = JSONObject(json).optJSONArray("goals").objects().mapNotNull(::goal)

    fun parseOne(json: String): MachineGoal? = runCatching { goal(JSONObject(json)) }.getOrNull()

    private fun goal(g: JSONObject): MachineGoal? {
        val id = g.optLong("id").takeIf { it > 0 } ?: return null
        val title = g.str("title") ?: return null
        val next = g.optJSONObject("next")
        return MachineGoal(
            id = id,
            title = title,
            repos = g.optJSONArray("repos").strings(),
            state = g.str("state") ?: "draft",
            nextAction = next?.str("action") ?: "none",
            nextText = next?.str("text") ?: "",
            parts = g.optJSONArray("tasks").objects().mapNotNull { t ->
                val agent = t.str("agent") ?: return@mapNotNull null
                GoalPart(t.str("repo"), agent, t.str("status") ?: "", t.str("label"),
                    branch = t.str("branch"), merged = t.optBoolean("merged"), result = t.str("result"), lastActivity = t.optLong("lastActivity"),
                    taskId = t.optLong("id"), kind = t.str("kind") ?: "code")
            }.let(::currentParts),
            closed = g.has("closedAt") && !g.isNull("closedAt"),
            nextAgent = next?.str("agent"),
            ship = Ships.parse(g.optJSONObject("ship")),
            check = Checks.parse(g.optJSONObject("check")),
            models = Models.parse(g),
            resolvedModels = Models.parseResolved(g),
            files = g.optJSONArray("images").objects().mapNotNull { i ->
                val fid = i.optLong("id").takeIf { it > 0 } ?: return@mapNotNull null
                GoalFile(fid, i.str("name") ?: return@mapNotNull null, i.str("mediaType") ?: "", i.str("kind") ?: "context", i.optLong("bytes"))
            },
        )
    }

    /** Merged and closed goals, newest first: the Done list, folded. */
    fun finished(goals: List<MachineGoal>): List<MachineGoal> = goals.filter { it.state !in ORDER }.sortedByDescending { it.id }

    /** The goals in play, in the order to act on them; newest first within a state. */
    fun inPlay(goals: List<MachineGoal>): List<MachineGoal> =
        goals.filter { it.state in ORDER }.sortedWith(compareBy<MachineGoal> { ORDER.indexOf(it.state) }.thenByDescending { it.id })

    /**
     * The newest part of each repo, in the order given: a restarted part's
     * older agents are history, as Sindri's currentParts counts them.
     */
    fun currentParts(parts: List<GoalPart>): List<GoalPart> {
        val newest = parts.groupBy { it.repo }.mapValues { (_, v) -> v.maxOf { it.taskId } }
        return parts.filter { newest[it.repo] == it.taskId }
    }

    /** What a part's status says, in words. */
    fun partLabel(status: String, kind: String = "code"): String = when (status) {
        "running" -> if (kind == "plan") "planning" else "working"
        "scheduled" -> "waiting on Claude usage"
        "needs-you" -> "needs you"
        "failed" -> "failed"
        "stopped" -> "stopped"
        "done" -> "done"
        else -> status
    }

    /** Why a machine offers no projects for a new goal: none cloned there, or it did not answer for them. */
    fun noProjects(label: String, answered: Boolean): String =
        if (answered) "No projects cloned on $label: Clone from GitHub to start a goal on one."
        else "$label is not answering for its projects."

    private val GITHUB_REPO = Regex("""^(?:(?:https?://)?(?:www\.)?github\.com/|git@github\.com:)?([A-Za-z0-9][A-Za-z0-9-]*)/([A-Za-z0-9._-]+?)(?:\.git)?/?$""")

    /** owner/name from what was typed (owner/name or its github.com link), or null; Sindri reads it the same way (sindri/clone.go). */
    fun gitHubRepoOf(text: String): String? {
        val m = GITHUB_REPO.matchEntire(text.trim()) ?: return null
        val name = m.groupValues[2]
        return if (name == "." || name == "..") null else "${m.groupValues[1]}/$name"
    }

    /** The checks on a new goal, as Sindri's: a title of at most 200, at most 4 projects. */
    fun checkNew(title: String, repos: List<String>, models: GoalModels = GoalModels(), aliases: List<String> = Models.ALIASES): String? = when {
        title.isBlank() -> "What should be done?"
        title.trim().length > 200 -> "At most 200 characters; put the rest on the desktop as context"
        repos.size > 4 -> "At most 4 projects"
        else -> Models.checkAll(models, aliases)
    }

    /** Sindri's limits on a goal's files: 10 MB each, 8 a goal, a name of at most 200. */
    const val MAX_FILE_BYTES = 10 shl 20
    const val MAX_FILES = 8

    /** Why [name] of [bytes] can't be attached (given [already] chosen), or null. Sindri takes any file type. */
    fun checkFile(name: String, bytes: Long, already: Int): String? = when {
        name.isBlank() || name.length > 200 -> "A file name must be 1 to 200 characters"
        bytes <= 0 -> "$name is empty"
        bytes > MAX_FILE_BYTES -> "$name is over 10 MB"
        already >= MAX_FILES -> "At most $MAX_FILES files on a goal"
        else -> null
    }

    /** 1.5 KB, 2 MB: a file's size for a row. */
    fun size(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(java.util.Locale.US, bytes / 1024.0)
        else -> "%.1f MB".format(java.util.Locale.US, bytes / 1048576.0)
    }

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) (opt(k) as? String)?.ifEmpty { null } else null
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).ifEmpty { null } }
}
