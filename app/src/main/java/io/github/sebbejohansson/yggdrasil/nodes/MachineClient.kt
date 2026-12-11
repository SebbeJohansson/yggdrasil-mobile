package io.github.sebbejohansson.yggdrasil.nodes

import io.github.sebbejohansson.yggdrasil.core.NetMeter
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * One machine's parts over the tailnet (https://<host>:<the part's port>,
 * Machines.PORTS), with that machine's owner token. Blocking: call it off
 * the main thread.
 */
open class MachineClient(private val machine: Machine, private val token: String) {
    /** The body of a 2xx answer from [part]; anything else is an IOException with the part's words. */
    protected open fun call(part: String, method: String, path: String, body: JSONObject? = null, timeoutMs: Int = 8_000): String =
        String(request(part, method, path, body, timeoutMs, "application/json"), Charsets.UTF_8)

    /** A 2xx answer's raw bytes, for what isn't text (a screenshot). */
    protected open fun bytes(part: String, path: String, timeoutMs: Int = 15_000): ByteArray =
        request(part, "GET", path, null, timeoutMs, "image/*")

    private fun request(part: String, method: String, path: String, body: JSONObject?, timeoutMs: Int, accept: String): ByteArray {
        val connection = URL(Machines.part(machine, part) + path).openConnection() as HttpURLConnection
        val start = System.nanoTime()
        var moved = (body?.toString()?.length ?: 0).toLong()
        try {
            connection.requestMethod = method
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs * 2
            if (path != "/health") connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", accept)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val data = stream?.use { it.readBytes() } ?: ByteArray(0)
            moved += data.size
            if (status !in 200..299) {
                val text = String(data, Charsets.UTF_8)
                val said = runCatching { JSONObject(text).optString("error") }.getOrNull()?.ifBlank { null } ?: text.take(200)
                throw IOException("${machine.label}'s $part answered $status${if (said.isNotBlank()) ": $said" else ""}")
            }
            return data
        } finally {
            NetMeter.count("nodes", machine.id, moved, (System.nanoTime() - start) / 1_000_000)
            connection.disconnect()
        }
    }

    /** Sindri's /health: every machine that publishes anything runs Sindri. */
    fun health(): MachineHealth = Machines.parseHealth(call("sindri", "GET", "/health", timeoutMs = 4_000))

    fun sessions(me: String, now: java.time.Instant) = Machines.deviceSessions(
        machine = machine,
        me = me,
        now = now,
        sessionsJson = call("sindri", "GET", "/v1/sessions"),
        // Cloud and projects are extras: the sessions show without them.
        cloudJson = runCatching { call("sindri", "GET", "/v1/cloud") }.getOrNull(),
        projectsJson = runCatching { call("sindri", "GET", "/v1/projects") }.getOrNull(),
    )

    /** Does one call on Sindri; for a new cloud session, its link. */
    fun send(c: Machines.Call): String? {
        val answer = call("sindri", c.method, c.path, c.body, timeoutMs = c.timeoutMs)
        return runCatching { JSONObject(answer).optString("url").ifBlank { null } }.getOrNull()
    }

    /**
     * A message for its Norn (POST /v1/ask), which answers it or hands it on,
     * as the desktop's ask window does. [session] keeps the conversation going
     * there. A model can take a while, so this waits up to two minutes.
     */
    fun ask(question: String, session: String): String {
        val body = JSONObject().put("question", question.take(4000)).put("session", session)
        return JSONObject(call("norn", "POST", "/v1/ask", body, timeoutMs = 60_000)).optString("answer")
    }

    /**
     * Claude and Copilot usage there (Sindri's GET /v1/usage): one goal's or
     * one Ask conversation's whole, or the last week's; with the Claude
     * window and Copilot's month either way.
     */
    fun usage(goal: Long? = null, session: String? = null): UsageReport =
        Usage.parse(call("sindri", "GET", Usage.path(goal, session), timeoutMs = 15_000))

    /**
     * Calls this phone made to Claude itself, so they count there (POST
     * /v1/usage); at most 500. A Sindri from before it answers 404 or 405
     * (Usage.unsupported). The number Sindri took.
     */
    fun reportUsage(device: String, rows: List<io.github.sebbejohansson.yggdrasil.core.UsageRow>): Int =
        JSONObject(call("sindri", "POST", "/v1/usage", Usage.postBody(device, rows), timeoutMs = 15_000)).optInt("received")

    /** Its goals (Sindri's GET /v1/goals). */
    /** What Sindri says can be picked (GET /v1/models); null from an older Sindri without the route, or when it can't be read. */
    fun models(): ModelCatalog? = runCatching { ModelCatalog.parse(call("sindri", "GET", "/v1/models", timeoutMs = 4_000)) }.getOrNull()

    fun goals(): List<MachineGoal> = Goals.parse(call("sindri", "GET", "/v1/goals"))

    /**
     * A draft goal from an answer of its Norn's that holds a ```goal block (POST /v1/ask/goal):
     * Norn drafts nothing itself, it creates the goal at Sindri. The goal's draft and id.
     */
    fun makeGoal(text: String, session: String): Pair<GoalDraft, Long> =
        GoalDrafts.parseMade(call("norn", "POST", "/v1/ask/goal", GoalDrafts.requestBody(text, session), timeoutMs = 30_000))
            ?: error("it made no goal from that answer")

    /** A new draft goal in [repos]; [source] and [context] are an imported candidate's. */
    fun createGoal(title: String, repos: List<String>, source: String = "manual", context: String = "", models: GoalModels? = null): MachineGoal? {
        val body = JSONObject().put("title", title.trim()).put("repos", org.json.JSONArray(repos)).put("source", source)
        if (models != null && models.isSet) models.toJson().let { b -> body.put("models", b.get("models")).put("autoModel", b.get("autoModel")) }
        if (context.isNotBlank()) body.put("context", context.trim())
        return Goals.parseOne(call("sindri", "POST", "/v1/goals", body))
    }

    /**
     * Attaches a file to a goal as context (POST /v1/goals/{id}/images, base64 in JSON): a picture
     * is a design, any other file background for the agents; Sindri decides which from the name.
     */
    fun addGoalFile(goal: Long, name: String, data: ByteArray) {
        call("sindri", "POST", "/v1/goals/$goal/images",
            JSONObject().put("name", name).put("data", java.util.Base64.getEncoder().encodeToString(data)), timeoutMs = 60_000)
    }

    /** Changes which model each phase runs on (PATCH /v1/goals/{id}); `models` replaces the whole object. */
    fun setGoalModels(id: Long, models: GoalModels): MachineGoal? =
        Goals.parseOne(call("sindri", "PATCH", "/v1/goals/$id", models.toJson(), timeoutMs = 15_000))

    /**
     * What could become a goal there (Sindri's GET /v1/goals/candidates):
     * [from] is todo, linear or github; [project], [query] and [assignee] narrow it.
     */
    fun candidates(from: String, project: String?, query: String, assignee: String): List<GoalCandidate> {
        val params = mutableListOf("from" to from)
        project?.let { params += "project" to it }
        if (from != "todo") {
            query.trim().ifEmpty { null }?.let { params += "query" to it }
            params += "assignee" to assignee
        }
        val path = "/v1/goals/candidates?" + params.joinToString("&") { (k, v) -> k + "=" + java.net.URLEncoder.encode(v, "UTF-8") }
        return Goals.parseCandidates(call("sindri", "GET", path, timeoutMs = 15_000))
    }

    /**
     * Clones a GitHub repo into Sindri's projects folder there (POST /v1/projects {repo}),
     * where Sindri, its goals and this tab look. Sindri gives a clone up to five minutes,
     * so this reads for six.
     */
    fun cloneProject(repo: String) {
        call("sindri", "POST", "/v1/projects", JSONObject().put("repo", repo), timeoutMs = 180_000)
    }

    /** What the machine runs and its last upgrade from a dashboard (Sindri's GET /v1/upgrade). */
    fun upgradeStatus(): UpgradeStatus = Upgrades.parseStatus(call("sindri", "GET", "/v1/upgrade"))

    /** Starts `ygg upgrade [version]` there (POST /v1/upgrade): it answers at once, the upgrade runs on. */
    fun startUpgrade(version: String): UpgradeRun =
        Upgrades.parseRun(JSONObject(call("sindri", "POST", "/v1/upgrade", JSONObject().put("version", version), timeoutMs = 15_000)))

    /** Its projects' cleanup: what can go and the last run (Sindri's GET /v1/cleanup). Sizes take a moment on big trees. */
    fun cleanup(): CleanupStatus = Cleanup.parseStatus(call("sindri", "GET", "/v1/cleanup", timeoutMs = 30_000))

    /** Cleans the quiet projects now, or [project] however recent (POST /v1/cleanup). */
    fun cleanNow(project: String? = null): CleanupRun = Cleanup.parseRun(JSONObject(call(
        "sindri", "POST", "/v1/cleanup", JSONObject().apply { project?.let { put("project", it) } }, timeoutMs = 60_000,
    )))

    /** Starts a draft: one coding agent per project. */
    fun startGoal(id: Long) { call("sindri", "POST", "/v1/goals/$id/start", JSONObject(), timeoutMs = 15_000) }

    /**
     * Ships a finished goal (POST /v1/goals/{id}/ship): Sindri pushes every
     * unmerged branch, opens a pull request per repo and watches them; it
     * answers at once, so the wait is for the pull requests to open. [force]
     * ships past a goal check that failed or needs you (Sindri refuses a
     * goal still being checked without it).
     */
    fun shipGoal(id: Long, force: Boolean = false): GoalShip? = Ships.parseOne(call("sindri", "POST", "/v1/goals/$id/ship",
        JSONObject().apply { if (force) put("force", true) }, timeoutMs = 90_000))

    /** Checks the goal again now in a fresh agent, whatever the last check said (POST /v1/goals/{id}/check); 409 while one runs. */
    fun recheckGoal(id: Long): GoalCheck? = Checks.parseOne(call("sindri", "POST", "/v1/goals/$id/check", JSONObject(), timeoutMs = 30_000))

    /** Whether finished goals are checked there, and how many rounds go back to the parts (GET /v1/settings/verify; 404 before checks). */
    fun verifySettings(): VerifySettings = Checks.parseSettings(call("sindri", "GET", "/v1/settings/verify", timeoutMs = 15_000))

    fun setVerifySettings(patch: JSONObject): VerifySettings = Checks.parseSettings(call("sindri", "PATCH", "/v1/settings/verify", patch, timeoutMs = 15_000))

    /** Stops shipping (DELETE /v1/goals/{id}/ship); the pull requests stay open. */
    fun stopShip(id: Long): GoalShip? = Ships.parseOne(call("sindri", "DELETE", "/v1/goals/$id/ship"))

    /** Your approval of every unmerged pull request at its head, for Sindri's merge gate (POST /v1/goals/{id}/ship/approve). */
    fun approveShip(id: Long): GoalShip? = Ships.parseOne(call("sindri", "POST", "/v1/goals/$id/ship/approve", JSONObject(), timeoutMs = 30_000))

    /** How goals ship there, and whether Claude's own /ship would be used now (GET /v1/settings/ship). */
    fun shipSettings(): ShipSetup = Ships.parseSetup(call("sindri", "GET", "/v1/settings/ship", timeoutMs = 15_000))

    /**
     * Changes the fields in [patch] (Ships.patch); the answer is the settings and probe after.
     * Android's HttpURLConnection takes PATCH (the desktop JDK's would refuse it), and Sindri has no other verb for it.
     */
    fun setShipSettings(patch: JSONObject): ShipSetup = Ships.parseSetup(call("sindri", "PATCH", "/v1/settings/ship", patch, timeoutMs = 15_000))

    /** A goal whose parts wait on Claude usage tries again now. */
    fun resumeGoal(id: Long) { call("sindri", "POST", "/v1/goals/$id/resume", JSONObject()) }

    /** Closes a goal without merging the rest (its unmerged branches go); reopen brings it back. */
    fun closeGoal(id: Long) { call("sindri", "POST", "/v1/goals/$id/close", JSONObject(), timeoutMs = 30_000) }

    fun reopenGoal(id: Long) { call("sindri", "POST", "/v1/goals/$id/reopen", JSONObject()) }

    /** Starts a part's repo again with a new agent, from the newest base. */
    fun restartPart(id: Long, repo: String) {
        call("sindri", "POST", "/v1/goals/$id/parts/${java.net.URLEncoder.encode(repo, "UTF-8").replace("+", "%20")}/restart", JSONObject(), timeoutMs = 30_000)
    }

    /** A goal part's agent: status, last words, what it waits on you for. */
    fun agent(id: String): AgentDetail = GoalWork.parseAgent(call("sindri", "GET", "/v1/agents/${enc(id)}"))

    /** A reply to a goal part's agent; waits out a busy turn (queue), and resumes a finished one. */
    fun promptAgent(id: String, text: String) {
        call("sindri", "POST", "/v1/agents/${enc(id)}/prompt", JSONObject().put("text", text).put("queue", true), timeoutMs = 30_000)
    }

    /** Allows or denies a tool the agent waits on. */
    fun allowTool(id: String, requestId: String, allow: Boolean) {
        call("sindri", "POST", "/v1/agents/${enc(id)}/permissions/${enc(requestId)}", JSONObject().put("allow", allow))
    }

    /** Answers the agent's questions, by question text. */
    fun answerQuestions(id: String, requestId: String, answers: Map<String, String>) {
        call("sindri", "POST", "/v1/agents/${enc(id)}/permissions/${enc(requestId)}", JSONObject().put("answers", JSONObject(answers)))
    }

    /** A part's branch: commits, files and diff. */
    fun review(id: String): GoalReview = GoalWork.parseReview(call("sindri", "GET", "/v1/agents/${enc(id)}/review", timeoutMs = 20_000))

    /**
     * A screenshot's bytes (GET /v1/agents/{id}/screenshots/{name}), by the
     * name the review listed: the path is built here, not taken from the
     * review's url, so it always goes to this machine with its token.
     */
    fun screenshot(id: String, name: String): ByteArray = bytes("sindri", "/v1/agents/${enc(id)}/screenshots/${enc(name)}")

    /**
     * Merges the part's branch into the branch it was cut from, in that
     * machine's checkout. Sindri refuses a goal's branch no check has passed on;
     * [force] merges past a check that is not running.
     */
    fun mergePart(id: String, force: Boolean = false) {
        call("sindri", "POST", "/v1/agents/${enc(id)}/merge", JSONObject().apply { if (force) put("force", true) }, timeoutMs = 60_000)
    }

    /** Pushes the part's branch and opens a GitHub pull request; its link. */
    fun pullRequest(id: String): String? =
        JSONObject(call("sindri", "POST", "/v1/agents/${enc(id)}/pull-request", JSONObject(), timeoutMs = 90_000)).optString("url").ifBlank { null }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /**
     * The end of a Claude Code session's transcript there (Yggdrasil's
     * GET /v1/sessions/claude/{id}/transcript). With [since] as the last read
     * said and the file unchanged, the text is left out: a reader polling it
     * moves a few bytes while nothing happens.
     */
    fun transcript(session: String, directory: String?, tail: Int, since: String?): RemoteTranscript {
        val query = buildString {
            append("?tail=").append(tail)
            directory?.let { append("&dir=").append(java.net.URLEncoder.encode(it, "UTF-8")) }
            since?.let { append("&since=").append(java.net.URLEncoder.encode(it, "UTF-8")) }
        }
        val o = JSONObject(call("sindri", "GET", "/v1/sessions/claude/${java.net.URLEncoder.encode(session, "UTF-8")}/transcript$query", timeoutMs = 15_000))
        return RemoteTranscript(o.optLong("size"), o.optLong("modified"), o.optString("text"), o.optBoolean("unchanged"))
    }

    /** Every part, as its Ratatoskr sees them. */
    fun parts(): List<PartState> = Machines.parseStatus(call("ratatoskr", "GET", "/v1/status"))

    /** Its open alerts, from its Gjallar. */
    fun alerts(): List<DirectAlert> = Machines.parseAlerts(call("gjallar", "GET", "/v1/alerts"))

    fun ackAlert(id: Long) { call("gjallar", "POST", "/v1/alerts/$id/ack", JSONObject()) }

    fun snoozeAlert(id: Long, until: java.time.Instant) {
        call("gjallar", "POST", "/v1/alerts/$id/snooze", JSONObject().put("until", until.toString()))
    }

    fun muteAlert(source: String, key: String, muted: Boolean) {
        call("gjallar", "POST", "/v1/mutes", JSONObject().put("source", source).put("key", key).put("muted", muted))
    }
}
