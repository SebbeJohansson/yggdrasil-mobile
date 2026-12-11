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

/**
 * What a machine's Sindri says can be picked (GET /v1/models): the aliases in
 * display order, what Auto gives each phase (`auto.plan`, `auto.code`,
 * `auto.default`) and the model when no rule matches (`fallback`, "" = the
 * CLI's own). An older Sindri said only `work` (plan and code) and `other`;
 * those stand in for a phase it doesn't name. [BUILT_IN] is used until it
 * answers and for a Sindri without the route.
 */
data class ModelCatalog(
    val aliases: List<String>,
    val autoPlan: String,
    val autoCode: String,
    val autoOther: String,
    val fallback: String,
) {
    /** What Auto gives [phase]. */
    fun auto(phase: String): String = when (phase) { "plan" -> autoPlan; "code" -> autoCode; else -> autoOther }

    companion object {
        val BUILT_IN = ModelCatalog(listOf("opus", "sonnet", "haiku", "fable"), "opus", "sonnet", "sonnet", "")

        /** Null when [text] isn't the route's answer, so the caller keeps the built-in list. */
        fun parse(text: String): ModelCatalog? {
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
            val list = o.optJSONArray("aliases") ?: return null
            val aliases = (0 until list.length()).mapNotNull { list.optString(it).trim().ifEmpty { null } }
            if (aliases.isEmpty()) return null
            val auto = o.optJSONObject("auto")
            fun pick(vararg keys: String) = keys.firstNotNullOfOrNull { k -> auto?.optString(k)?.trim()?.ifEmpty { null } }
            return ModelCatalog(
                aliases,
                pick("plan", "work") ?: BUILT_IN.autoPlan,
                pick("code", "work") ?: BUILT_IN.autoCode,
                pick("default", "other") ?: BUILT_IN.autoOther,
                o.optString("fallback"),
            )
        }
    }
}

/** What a phase runs on and what decided it, for the picker's "Using" line. */
data class Effective(val model: String, val why: String)

object Models {
    /** The names Sindri accepts besides a full model id (the built-in list; a machine's own is [ModelCatalog]). */
    val ALIASES = ModelCatalog.BUILT_IN.aliases

    /**
     * What [phase] runs on given [models], in Sindri's order: the phase's own
     * choice, then Other agents' (for plan and code), then Auto's rule, then the
     * machine's setting. Sindri decides for real; this only previews it.
     */
    fun effective(phase: String, models: GoalModels, cat: ModelCatalog): Effective {
        models[phase]?.let { return Effective(it, "picked here") }
        if (phase != "default") models.default?.let { return Effective(it, "from Everything else") }
        if (models.auto) return Effective(cat.auto(phase), "Auto")
        return Effective(cat.fallback.ifEmpty { "the CLI's own pick" }, "the machine's default")
    }

    /** The Auto row's line in the picker: what Auto gives each phase. */
    fun autoLine(cat: ModelCatalog): String =
        "For every phase left on Default: plan on ${cat.autoPlan}, code on ${cat.autoCode}, the other agents on ${cat.autoOther}."

    /** The Default chip of [phase]: what the phase runs on when nothing is picked for it. */
    fun defaultChip(phase: String, models: GoalModels, cat: ModelCatalog): String =
        "Default \u00b7 ${effective(phase, models.with(phase, null), cat).model}"

    /**
     * Why a typed value is no model, as Sindri would refuse it at creation:
     * an alias or a full id such as `claude-…`; null when it is fine or empty (not set).
     */
    fun check(phase: String, value: String, aliases: List<String> = ALIASES): String? {
        val v = value.trim()
        if (v.isEmpty() || v in aliases) return null
        if (Regex("^claude-[a-z0-9][a-z0-9.-]{0,60}(\\[1m\\])?$").matches(v)) return null
        return "models.$phase must be an alias (${aliases.joinToString(", ")}) or a full model id starting with claude-"
    }

    fun checkAll(models: GoalModels, aliases: List<String> = ALIASES): String? =
        MODEL_PHASES.firstNotNullOfOrNull { p -> models[p]?.let { check(p, it, aliases) } }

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
