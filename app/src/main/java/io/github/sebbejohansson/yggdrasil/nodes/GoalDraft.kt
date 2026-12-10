package io.github.sebbejohansson.yggdrasil.nodes

import org.json.JSONArray
import org.json.JSONObject

/** A goal drafted from an answer in Ask; nothing of it is stored until it is created. */
data class GoalDraft(
    val title: String,
    val context: String,
    val repos: List<String>,
    val source: String,
    /** Questions the goal should settle: shown to the person, not stored. */
    val open: List<String>,
)

/**
 * A goal made from an answer in Ask, the dashboard's "Make goal" (its
 * `goalDraft.ts`): Sindri drafts it (POST /v1/goals/draft, following the
 * guide Yggdrasil keeps for writing goals), then the draft is created like
 * any new goal. A Sindri without that route gets the answer's own "Goal:" /
 * "Done when:" text split here instead, so the button always has something
 * to make. Pure, so it is tested without a machine.
 */
object GoalDrafts {
    const val MAX_TITLE = 200
    const val MAX_CONTEXT = 20_000

    /** The body of POST /v1/goals/draft: the answer's words and the chat they came from. */
    fun requestBody(text: String, session: String?): JSONObject =
        JSONObject().put("text", text.take(MAX_CONTEXT)).apply { session?.let { put("session", it) } }

    /** Sindri's draft; null when it has no title (then the answer is split here). */
    fun parse(json: String): GoalDraft? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val title = o.optString("title").trim().take(MAX_TITLE)
        if (title.isEmpty()) return null
        return GoalDraft(
            title = title,
            context = o.optString("context").take(MAX_CONTEXT),
            repos = strings(o.optJSONArray("repos")),
            source = o.optString("source").ifBlank { "ask" }.take(300),
            open = strings(o.optJSONArray("open")),
        )
    }

    private fun strings(a: JSONArray?): List<String> =
        (0 until (a?.length() ?: 0)).mapNotNull { a!!.optString(it).trim().ifEmpty { null } }

    /** The first sentence of a goal as one line without markdown marks. */
    fun titleOf(text: String): String {
        val plain = text.replace(Regex("[`*_#>]"), "").replace(Regex("\\s+"), " ").trim()
        val sentence = Regex("^(.+?[.!?])(\\s|$)").find(plain)?.groupValues?.get(1) ?: plain
        return if (sentence.length > MAX_TITLE) sentence.take(MAX_TITLE - 1).trimEnd() + "…" else sentence
    }

    /**
     * A draft from an answer shaped "Goal: … Done when: … Open question: …":
     * an intro line ("Use this as the goal:") is left out, "Open question"
     * lines become [GoalDraft.open], and an answer with no "Goal:" is the
     * whole context. Null when there are no words.
     */
    fun local(text: String, session: String?): GoalDraft? {
        val body = text.replace("\r\n", "\n").trim()
        if (body.isEmpty()) return null
        val open = mutableListOf<String>()
        val kept = mutableListOf<String>()
        val question = Regex("^\\s*(?:\\*\\*)?open questions?(?:\\*\\*)?\\s*:?\\s*(.*)$", RegexOption.IGNORE_CASE)
        for (line in body.split('\n')) {
            val m = question.find(line)
            if (m != null) {
                m.groupValues[1].trim().takeIf { it.isNotEmpty() }?.let { open += it }
            } else {
                kept += line
            }
        }
        var context = kept.joinToString("\n").trim()
        val goalAt = Regex("^[>\\s]*(?:\\*\\*)?goal(?:\\*\\*)?\\s*:", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).find(context)
        if (goalAt != null) context = context.substring(goalAt.range.first)
        context = context.replace(Regex("^[>\\s]*", RegexOption.MULTILINE)) { it.value.replace(">", "") }.trim()
        val titleSource = if (goalAt != null) context.replace(Regex("^(?:\\*\\*)?goal(?:\\*\\*)?\\s*:\\s*", RegexOption.IGNORE_CASE), "") else context
        val title = titleOf(titleSource)
        if (title.isEmpty()) return null
        return GoalDraft(title, context.take(MAX_CONTEXT), emptyList(), if (session != null) "ask:$session".take(300) else "ask", open)
    }

    /** What to tell the person once the goal exists. */
    fun made(draft: GoalDraft, goal: MachineGoal, machine: String): String {
        val where = if (draft.repos.isEmpty()) "no project yet: pick one when you open it" else draft.repos.joinToString(", ")
        val open = if (draft.open.isEmpty()) "" else "\nTo settle: " + draft.open.joinToString(" · ")
        return "Draft goal ${goal.id} made on $machine (Code → Goals): ${goal.title}\n$where$open"
    }
}
