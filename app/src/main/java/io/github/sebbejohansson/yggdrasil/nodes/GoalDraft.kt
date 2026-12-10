package io.github.sebbejohansson.yggdrasil.nodes

import org.json.JSONArray
import org.json.JSONObject

/** The goal a Norn answer in Ask proposes, in the answer's ```goal block. */
data class GoalDraft(val title: String, val repos: List<String>, val context: String)

/**
 * A goal made from an answer in Ask, the dashboard's "Create goal". Norn,
 * told to by Yggdrasil's guide for writing goals, ends such an answer with a
 * fenced `goal` block of JSON; `POST /v1/ask/goal` on that machine's Norn
 * turns the answer into a draft goal at its Sindri. Pure, so it is tested
 * without a machine.
 */
object GoalDrafts {
    private val block = Regex("```goal\\s*\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)

    /** The last ```goal block of [text] with a title (the last wins, as on the dashboard); null when there is none. */
    fun of(text: String): GoalDraft? {
        val json = block.findAll(text).lastOrNull()?.groupValues?.get(1) ?: return null
        return parse(runCatching { JSONObject(json) }.getOrNull())
    }

    /** The body of POST /v1/ask/goal. */
    fun requestBody(text: String, session: String): JSONObject = JSONObject().put("text", text).put("session", session)

    /** The goal's id and draft from the 201 answer of POST /v1/ask/goal; null when it has no goal. */
    fun parseMade(json: String): Pair<GoalDraft, Long>? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val draft = parse(o.optJSONObject("draft")) ?: return null
        val id = o.optJSONObject("goal")?.optLong("id", 0) ?: 0
        return if (id > 0) draft to id else null
    }

    private fun parse(o: JSONObject?): GoalDraft? {
        val title = o?.optString("title")?.trim().orEmpty()
        if (o == null || title.isEmpty()) return null
        return GoalDraft(title, strings(o.optJSONArray("repos")), o.optString("context"))
    }

    private fun strings(a: JSONArray?): List<String> =
        (0 until (a?.length() ?: 0)).mapNotNull { a!!.optString(it).trim().ifEmpty { null } }

    /** What to tell the person once the goal exists. */
    fun made(draft: GoalDraft, id: Long, machine: String): String {
        val where = if (draft.repos.isEmpty()) "no project yet: pick one when you open it" else draft.repos.joinToString(", ")
        return "Draft goal $id made on $machine (Code → Goals): ${draft.title}\n$where"
    }
}
