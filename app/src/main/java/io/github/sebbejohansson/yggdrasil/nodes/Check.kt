package io.github.sebbejohansson.yggdrasil.nodes

import org.json.JSONArray
import org.json.JSONObject

/** One thing the goal asks for, as the checker judged it. */
data class CheckRequirement(val text: String, val met: Boolean, val repo: String?, val why: String?)

/** What went back to one part's agent. */
data class CheckSendBack(val repo: String, val missing: List<String>)

/** What the checking agent found. */
data class CheckVerdict(
    val pass: Boolean,
    val requirements: List<CheckRequirement>,
    /** Small fixes the checker committed itself. */
    val fixed: List<String>,
    val sendBack: List<CheckSendBack>,
    /** Mismatches it saw in the pictures. */
    val visual: List<String>,
)

/**
 * The fresh check of a goal whose parts are all done (the goal's `check`,
 * Sindri's verify.go): a new Claude agent with no memory of the work checks
 * each requirement in clean worktrees of the branches, runs the tests and
 * compares the pictures. It commits small fixes itself; bigger gaps go back
 * to the parts and a new check runs once they are done. The phone reads it,
 * asks for another, and can ship past one; the checking is the machine's.
 */
data class GoalCheck(
    val goalId: Long,
    /** checking, passed, failed (sent back to the parts) or needs-you (out of rounds, or no verdict). */
    val state: String,
    /** How many checks have failed. */
    val round: Int,
    /** The parts' heads the verdict is about; a new commit makes it stale. */
    val signature: String,
    val agent: String?,
    val startedAt: Long,
    val endedAt: Long?,
    val note: String?,
    val verdict: CheckVerdict?,
)

/** Whether a machine checks finished goals, and how many failed checks go back to the parts (GET /v1/settings/verify). */
data class VerifySettings(val on: Boolean, val maxRounds: Int)

object Checks {
    val LABEL = mapOf(
        "checking" to "Checking in a fresh agent",
        "passed" to "Check passed",
        "failed" to "Check failed: sent back to the parts",
        "needs-you" to "The check needs you",
    )

    fun label(state: String): String = LABEL[state] ?: state

    fun running(state: String): Boolean = state == "checking"

    /** Amber: a check that failed or needs you. */
    fun wantsYou(state: String): Boolean = state == "failed" || state == "needs-you"

    /**
     * Check again is offered on a goal whose parts are done (ready to review,
     * being verified, or held by a check that needs you), and never while a
     * check runs: Sindri answers 409 then.
     */
    fun canRecheck(goal: MachineGoal): Boolean {
        if (goal.closed || goal.state == "merged") return false
        val check = goal.check
        if (check != null && running(check.state)) return false
        return goal.state == "done" || (check != null && (goal.state == "verifying" || goal.state == "needs-you"))
    }

    /**
     * Ship anyway (force) is offered when only the check holds the goal back:
     * it failed or needs you, it is not running, and the goal is not shipping
     * already. Sindri refuses force otherwise.
     */
    fun canShipAnyway(goal: MachineGoal): Boolean {
        val check = goal.check ?: return false
        return !goal.closed && wantsYou(check.state) &&
            (goal.state == "verifying" || goal.state == "needs-you") &&
            goal.ship?.state?.let(Ships::active) != true
    }

    /** The check in a line: its round and when it ended, as the card's subtitle. */
    fun summary(c: GoalCheck): String = listOfNotNull(
        c.round.takeIf { it > 0 }?.let { "$it failed check${if (it == 1) "" else "s"}" },
        c.verdict?.let { v -> "${v.requirements.count { it.met }} of ${v.requirements.size} met".takeIf { v.requirements.isNotEmpty() } },
    ).joinToString(" · ")

    /** One requirement as a line: ✓ or ✗, the repo it is about, and why when it is not met. */
    fun requirementLine(r: CheckRequirement): String = buildString {
        append(if (r.met) "✓ " else "✗ ")
        append(r.text)
        r.repo?.let { append(" ($it)") }
    }

    /** The settings in a line. */
    fun settingsSummary(s: VerifySettings): String =
        if (!s.on) "finished goals are not checked"
        else "finished goals are checked in a fresh agent · up to ${s.maxRounds} round${if (s.maxRounds == 1) "" else "s"} back to the parts"

    /** Sindri takes 0 to 10 rounds. */
    fun rounds(n: Int): Int = n.coerceIn(0, 10)

    fun parse(o: JSONObject?): GoalCheck? {
        if (o == null) return null
        val state = o.str("state") ?: return null
        return GoalCheck(
            goalId = o.optLong("goalId"),
            state = state,
            round = o.optInt("round"),
            signature = o.str("signature") ?: "",
            agent = o.str("agent"),
            startedAt = o.optLong("startedAt"),
            endedAt = o.optLong("endedAt").takeIf { it > 0 },
            note = o.str("note"),
            verdict = o.optJSONObject("verdict")?.let { v ->
                CheckVerdict(
                    pass = v.optBoolean("pass"),
                    requirements = v.optJSONArray("requirements").objects().mapNotNull { r ->
                        val text = r.str("text") ?: return@mapNotNull null
                        CheckRequirement(text, r.optBoolean("met"), r.str("repo"), r.str("why"))
                    },
                    fixed = v.optJSONArray("fixed").strings(),
                    sendBack = v.optJSONArray("sendBack").objects().mapNotNull { s ->
                        val repo = s.str("repo") ?: return@mapNotNull null
                        CheckSendBack(repo, s.optJSONArray("missing").strings())
                    },
                    visual = v.optJSONArray("visual").strings(),
                )
            },
        )
    }

    fun parseOne(json: String): GoalCheck? = runCatching { parse(JSONObject(json)) }.getOrNull()

    fun parseSettings(json: String): VerifySettings {
        val o = JSONObject(json)
        return VerifySettings(on = o.optBoolean("on", true), maxRounds = o.optInt("maxRounds", 3))
    }

    /** The PATCH body for what changed; Sindri wants at least one field. */
    fun patch(old: VerifySettings, new: VerifySettings): JSONObject = JSONObject().apply {
        if (new.on != old.on) put("on", new.on)
        if (new.maxRounds != old.maxRounds) put("maxRounds", rounds(new.maxRounds))
    }

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) (opt(k) as? String)?.ifEmpty { null } else null
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).ifEmpty { null } }
}
