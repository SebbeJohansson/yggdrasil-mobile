package io.github.sebbejohansson.yggdrasil.nodes

import org.json.JSONObject

/** The phases a goal can pick a model for: plan and code are work agents, default is every other one (its checks). */
val MODEL_PHASES = listOf("plan", "code", "default")

/**
 * Which model each phase of a goal runs on (Sindri's `models` and `autoModel`
 * on a goal). A phase left empty falls to `default`, then to Auto's rule
 * (work agents on opus, the rest on sonnet) when Auto is on, then to the
 * machine's own setting. Sindri owns that order; the phone only edits the
 * choice and shows what it resolved to.
 */
data class GoalModels(
    val plan: String? = null,
    val code: String? = null,
    val default: String? = null,
    val auto: Boolean = false,
) {
    operator fun get(phase: String): String? = when (phase) { "plan" -> plan; "code" -> code; else -> default }

    fun with(phase: String, value: String?): GoalModels = when (phase) {
        "plan" -> copy(plan = value)
        "code" -> copy(code = value)
        else -> copy(default = value)
    }

    val isSet: Boolean get() = auto || plan != null || code != null || default != null

    /** The body fields Sindri takes on POST and PATCH: `models` (the whole object) and `autoModel`. */
    fun toJson(): JSONObject = JSONObject().put("models", JSONObject().also { o ->
        MODEL_PHASES.forEach { p -> this[p]?.let { o.put(p, it) } }
    }).put("autoModel", auto)
}

/** What a phase resolved to and which rule decided it, as Sindri's `resolvedModels` says. */
data class ResolvedModel(val model: String, val rule: String)

object Models {
    /** The names Sindri accepts besides a full model id. */
    val ALIASES = listOf("opus", "sonnet", "haiku", "fable")

    /**
     * Why a typed value is no model, as Sindri would refuse it at creation:
     * an alias or a full id such as `claude-…`; null when it is fine or empty (not set).
     */
    fun check(phase: String, value: String): String? {
        val v = value.trim()
        if (v.isEmpty() || v in ALIASES) return null
        if (Regex("^claude-[a-z0-9][a-z0-9.-]{0,60}(\\[1m\\])?$").matches(v)) return null
        return "models.$phase must be an alias (${ALIASES.joinToString(", ")}) or a full model id starting with claude-"
    }

    fun checkAll(models: GoalModels): String? = MODEL_PHASES.firstNotNullOfOrNull { p -> models[p]?.let { check(p, it) } }

    fun parse(goal: JSONObject): GoalModels {
        val m = goal.optJSONObject("models")
        fun pick(k: String) = m?.takeIf { it.has(k) && !it.isNull(k) }?.optString(k)?.trim()?.ifEmpty { null }
        return GoalModels(pick("plan"), pick("code"), pick("default"), goal.optBoolean("autoModel"))
    }

    fun parseResolved(goal: JSONObject): Map<String, ResolvedModel> {
        val r = goal.optJSONObject("resolvedModels") ?: return emptyMap()
        return MODEL_PHASES.mapNotNull { p ->
            r.optJSONObject(p)?.let { p to ResolvedModel(it.optString("model"), it.optString("rule")) }
        }.toMap()
    }

    /** The rule's name in words, for the goal's model line. */
    fun ruleLabel(rule: String): String = when (rule) {
        "models.plan", "models.code", "models.default" -> "set for this goal"
        "auto" -> "auto"
        "fallback" -> "the machine's default"
        else -> rule
    }

    /** "plan: opus (set for this goal)", with the model blank (the CLI's own pick) as "its own default". */
    fun describe(phase: String, r: ResolvedModel): String =
        "$phase: ${r.model.ifEmpty { "its own default" }} (${ruleLabel(r.rule)})"
}
