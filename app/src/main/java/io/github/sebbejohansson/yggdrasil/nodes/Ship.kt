package io.github.sebbejohansson.yggdrasil.nodes

import org.json.JSONArray
import org.json.JSONObject

/**
 * A goal being shipped by its machine's Sindri (the goal's `ship`, and
 * POST/DELETE /v1/goals/{id}/ship): a pull request per repo, CI and reviews
 * watched there, failures sent back to the part's agent, and every pull
 * request merged with a merge commit once all are green and approved. The
 * phone only starts, reads and stops it; the git and GitHub work is the
 * machine's.
 */
data class ShipPart(
    val repo: String,
    val agent: String,
    /** The pull request; null when it could not be opened. */
    val url: String?,
    /** sindri, or native when Claude Code's own /ship watches this pull request. */
    val mode: String,
    /** pending, failing or passing; null before CI has said anything. */
    val ci: String?,
    /** approved, changes-requested or waiting. */
    val review: String?,
    val conflicts: Boolean,
    val merged: Boolean,
    /** How many times its failures went back for a fix. */
    val rounds: Int,
    /** Its agent is working on a fix now. */
    val fixing: Boolean,
    val error: String?,
    /**
     * How far Claude's /ship got: opened, sent, watching or refused; stalled
     * when it pushed nothing to a failing pull request for 30 minutes and
     * Sindri took over (the mode is sindri again then).
     */
    val nativeState: String?,
    val nativeVersion: String?,
    /** The head you approved through Sindri; a later push needs a new approval. */
    val approvedSha: String? = null,
) {
    val native: Boolean get() = mode == "native"
}

data class GoalShip(
    val goalId: Long,
    /** shipping, awaiting-approval, shipped, needs-you or stopped. */
    val state: String,
    /** you, or night when the night shift shipped it. */
    val by: String,
    val startedAt: Long,
    val updatedAt: Long,
    /** Why it needs you, or what happened last. */
    val note: String?,
    val parts: List<ShipPart>,
)

/** How a machine ships goals (GET /v1/settings/ship's `settings`). */
data class ShipSettings(
    /** Fixes a pull request gets before it needs you. */
    val maxRounds: Int,
    /** Ship the night shift's goals once their parts are done. */
    val night: Boolean,
    /** auto, allowlist or off: when Claude's own /ship is used. */
    val native: String,
    /** Claude Code versions whose /ship is known to work there. */
    val nativeVersions: List<String>,
    /** Versions whose /ship refused to start there. */
    val nativeBroken: List<String>,
    /** The permission mode the /ship pane runs in. */
    val nativePermissionMode: String,
)

/** Whether a Claude part would ship with Claude's /ship now, and why not (the probe). */
data class ShipProbe(val use: Boolean, val trial: Boolean, val version: String?, val why: String?)

data class ShipSetup(val settings: ShipSettings, val probe: ShipProbe)

object Ships {
    /** Watched by Sindri now: Stop shipping applies, and a second Ship is refused. */
    fun active(state: String): Boolean = state == "shipping" || state == "awaiting-approval"

    /** What wants you, in amber: an approval, or a ship out of rounds, in conflict or failed. */
    fun wantsYou(state: String): Boolean = state == "awaiting-approval" || state == "needs-you"

    /** Sindri stops a ship that is watched or needs you; a shipped or stopped one is over. */
    fun stoppable(ship: GoalShip?): Boolean = ship != null && (active(ship.state) || ship.state == "needs-you")

    /**
     * Ship is offered on a finished goal (Sindri ships only `done`) that is not
     * already shipping; a stopped ship or one that needs you can go again.
     */
    fun canShip(goal: MachineGoal): Boolean = goal.state == "done" && !goal.closed && goal.ship?.state?.let(::active) != true

    /**
     * Approve is offered while every pull request is green and one waits for an
     * approval: GitHub never lets you approve a pull request opened under your
     * own login, so Sindri records yours (POST /v1/goals/{id}/ship/approve).
     */
    fun canApprove(goal: MachineGoal): Boolean = !goal.closed && (goal.ship?.state == "awaiting-approval" || goal.nextAction == "approve")

    val LABEL = mapOf(
        "shipping" to "Shipping",
        "awaiting-approval" to "Awaiting approval",
        "shipped" to "Shipped",
        "needs-you" to "Shipping needs you",
        "stopped" to "Shipping stopped",
    )

    fun label(state: String): String = LABEL[state] ?: state

    /** What one pull request is at, in words: "CI passing · approved · fix 1 of 3". */
    fun partLine(p: ShipPart, maxRounds: Int? = null): String = listOfNotNull(
        when {
            p.merged -> "merged"
            p.url == null -> "no pull request"
            else -> null
        },
        if (p.merged) null else p.ci?.let { "CI $it" },
        if (p.merged) null else when (p.review) {
            "approved" -> "approved"
            "changes-requested" -> "changes requested"
            "waiting" -> "waiting for review"
            else -> null
        },
        if (p.conflicts && !p.merged) "conflicts" else null,
        if (p.fixing) "fixing" else null,
        p.rounds.takeIf { it > 0 }?.let { r -> if (maxRounds != null) "fix $r of $maxRounds" else "$r fix${if (r == 1) "" else "es"}" },
        when {
            p.nativeState == "stalled" -> "Claude's /ship stalled; Sindri took over"
            p.native -> "Claude's /ship${p.nativeState?.let { " $it" } ?: ""}"
            else -> null
        },
    ).joinToString(" · ")

    /** A pull request that wants you: failing, changes asked for, in conflict, refused by /ship, or an error. */
    fun partWantsYou(p: ShipPart): Boolean = !p.merged &&
        (p.error != null || p.conflicts || p.ci == "failing" || p.review == "changes-requested" || p.nativeState == "refused")

    /** The words for the probe: whether Claude's /ship would be used now, and why not. */
    fun probeLine(p: ShipProbe): String = when {
        p.use && p.trial -> "Claude's /ship: tried once on ${p.version ?: "this version"} at the next ship"
        p.use -> "Claude's /ship: used${p.version?.let { " ($it)" } ?: ""}"
        else -> "Claude's /ship: not used${p.why?.let { ": $it" } ?: ""}"
    }

    /** The settings in a line: rounds, the night shift, and when Claude's /ship is used. */
    fun summary(s: ShipSettings): String = listOf(
        "up to ${s.maxRounds} fix round${if (s.maxRounds == 1) "" else "s"}",
        if (s.night) "ships the night's goals" else "the night's goals wait for you",
        "Claude's /ship ${NATIVE_LABEL[s.native] ?: s.native}",
    ).joinToString(" · ")

    /** native's choices, as Sindri takes them. */
    val NATIVE = listOf("auto", "allowlist", "off")

    val NATIVE_LABEL = mapOf("auto" to "tried on new versions", "allowlist" to "on known versions only", "off" to "never")

    /** The /ship pane's permission modes; never bypassPermissions, where /ship refuses. */
    val PERMISSION_MODES = listOf("default", "acceptEdits", "plan", "auto")

    /** Sindri takes 0 to 10 rounds. */
    fun rounds(n: Int): Int = n.coerceIn(0, 10)

    fun parse(o: JSONObject?): GoalShip? {
        if (o == null) return null
        val state = o.str("state") ?: return null
        return GoalShip(
            goalId = o.optLong("goalId"),
            state = state,
            by = o.str("by") ?: "you",
            startedAt = o.optLong("startedAt"),
            updatedAt = o.optLong("updatedAt"),
            note = o.str("note"),
            parts = o.optJSONArray("parts").objects().mapNotNull { p ->
                val repo = p.str("repo") ?: return@mapNotNull null
                ShipPart(
                    repo = repo,
                    agent = p.str("agent") ?: "",
                    url = p.str("url"),
                    mode = p.str("mode") ?: "sindri",
                    ci = p.str("ci"),
                    review = p.str("review"),
                    conflicts = p.optBoolean("conflicts"),
                    merged = p.optBoolean("merged"),
                    rounds = p.optInt("rounds"),
                    fixing = p.optBoolean("fixing"),
                    error = p.str("error"),
                    nativeState = p.str("nativeState"),
                    nativeVersion = p.str("nativeVersion"),
                    approvedSha = p.str("approvedSha"),
                )
            },
        )
    }

    fun parseOne(json: String): GoalShip? = runCatching { parse(JSONObject(json)) }.getOrNull()

    fun parseSetup(json: String): ShipSetup {
        val o = JSONObject(json)
        val s = o.optJSONObject("settings") ?: JSONObject()
        val n = o.optJSONObject("native") ?: JSONObject()
        return ShipSetup(
            settings = ShipSettings(
                maxRounds = s.optInt("maxRounds", 3),
                night = s.optBoolean("night", true),
                native = s.str("native") ?: "auto",
                nativeVersions = s.optJSONArray("nativeVersions").strings(),
                nativeBroken = s.optJSONArray("nativeBroken").strings(),
                nativePermissionMode = s.str("nativePermissionMode") ?: "acceptEdits",
            ),
            probe = ShipProbe(n.optBoolean("use"), n.optBoolean("trial"), n.str("version"), n.str("why")),
        )
    }

    /** The PATCH body for what changed from [old] to [new]; only those fields, as Sindri leaves the rest. */
    fun patch(old: ShipSettings, new: ShipSettings): JSONObject = JSONObject().apply {
        if (new.maxRounds != old.maxRounds) put("maxRounds", rounds(new.maxRounds))
        if (new.night != old.night) put("night", new.night)
        if (new.native != old.native) put("native", new.native)
        if (new.nativeVersions != old.nativeVersions) put("nativeVersions", JSONArray(new.nativeVersions))
        if (new.nativeBroken != old.nativeBroken) put("nativeBroken", JSONArray(new.nativeBroken))
        if (new.nativePermissionMode != old.nativePermissionMode) put("nativePermissionMode", new.nativePermissionMode)
    }

    /** A Yggdrasil from before shipping answers 404 for its settings. */
    fun unsupported(message: String?): Boolean = message != null && "answered 404" in message

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) (opt(k) as? String)?.ifEmpty { null } else null
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).ifEmpty { null } }
}
