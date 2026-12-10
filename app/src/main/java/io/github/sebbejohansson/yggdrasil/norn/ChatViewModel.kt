package io.github.sebbejohansson.yggdrasil.norn

import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.sebbejohansson.yggdrasil.AppContainer
import io.github.sebbejohansson.yggdrasil.llm.LlmMessage
import io.github.sebbejohansson.yggdrasil.llm.LlmRouter
import io.github.sebbejohansson.yggdrasil.llm.Privacy
import io.github.sebbejohansson.yggdrasil.llm.ProviderStatus
import io.github.sebbejohansson.yggdrasil.llm.litert.LiteRtEmbedder
import io.github.sebbejohansson.yggdrasil.llm.litert.LiteRtLmProvider
import io.github.sebbejohansson.yggdrasil.model.DownloadState
import io.github.sebbejohansson.yggdrasil.model.LocalModel
import io.github.sebbejohansson.yggdrasil.model.ModelCatalog
import io.github.sebbejohansson.yggdrasil.model.ModelDownloads
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProviderRow(val name: String, val status: ProviderStatus, val leavesDevice: Boolean)

data class ChatUiState(
    /** What you see: your words and Norn's answers. */
    val messages: List<LlmMessage> = emptyList(),
    /** The answer being written right now. */
    val pending: String? = null,
    val providers: List<ProviderRow> = emptyList(),
    val download: DownloadState? = null,
    val allowClaude: Boolean = false,
    val backend: String? = null,
    val error: String? = null,
    val conversations: List<Conversation> = emptyList(),
    val conversationId: Long? = null,
    val memories: List<Memory> = emptyList(),
    /** Facts learned from the last message, shown for a moment under it. */
    val learned: List<String> = emptyList(),
    val learning: Boolean = true,
    val embedderReady: Boolean = false,
    val embedderDownload: DownloadState? = null,
    /** The download waits for a network connection. */
    val downloadWaiting: Boolean = false,
    /** Until when names go to Claude unswapped (epoch ms); 0 or past when they're swapped. */
    val namesOffUntil: Long = 0,
    /** The machine whose Norn answers the Ask tab, by name; null when this phone does. */
    val answeredBy: String? = null,
    /** What the open chat used of Claude (and Copilot, on a machine); null before it used any. */
    val usage: io.github.sebbejohansson.yggdrasil.nodes.UsageReport? = null,
    /** Where [usage] was read: "VPS's Sindri" or "this phone". */
    val usageFrom: String? = null,
    /** What "Make goal" on an answer did: the goal made, or why not. */
    val goalNote: String? = null,
) {
    val busy get() = pending != null
}

/** Norn's own switches: learning from what you say. */
class NornSettings(context: Context) {
    private val prefs = context.getSharedPreferences("norn", Context.MODE_PRIVATE)
    var learning: Boolean
        get() = prefs.getBoolean("learning", true)
        set(v) = prefs.edit { putBoolean("learning", v) }

    /**
     * Until when names go to Claude as they are (epoch ms), the desktop's
     * send-names switch: for getting by without the local model a while.
     */
    var namesOffUntil: Long
        get() = prefs.getLong("names_off_until", 0)
        set(v) = prefs.edit { putLong("names_off_until", v) }

    /**
     * Who answers the Ask tab: null for this phone, or a machine's id
     * (nodes/), whose own Norn answers, as the desktop dashboard's
     * "Assistant: <machine>" picker does.
     */
    var answeredBy: String?
        get() = prefs.getString("answered_by", null)?.ifBlank { null }
        set(v) = prefs.edit { putString("answered_by", v ?: "") }
}

class ChatViewModel(
    private val llm: LlmRouter,
    private val local: LiteRtLmProvider,
    private val model: LocalModel,
    private val downloads: ModelDownloads,
    private val chat: NornChat,
    private val brain: Brain,
    private val embedder: LiteRtEmbedder,
    private val settings: NornSettings,
    /** Your machines reached directly: one of them may answer instead of the phone. */
    private val machines: io.github.sebbejohansson.yggdrasil.nodes.MachineService? = null,
    /** The phone's own Claude calls, for the usage line of a chat this phone answered. */
    private val usage: io.github.sebbejohansson.yggdrasil.core.UsageStore? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(
        ChatUiState(learning = settings.learning, embedderReady = embedder.ready(), namesOffUntil = settings.namesOffUntil),
    )
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var generation: Job? = null

    init {
        settings.answeredBy?.let { id -> _state.update { it.copy(answeredBy = machines?.machines()?.firstOrNull { m -> m.id == id }?.label ?: id) } }
        refreshProviders()
        viewModelScope.launch {
            chat.openLatest()
            showChat()
            refreshMemory()
        }
        viewModelScope.launch { brain.changes.flow.collect { refreshMemory() } }
        // The downloads run as background jobs; the screen only follows them.
        viewModelScope.launch {
            // WorkManager remembers a finished download: load the model only after one this screen saw run.
            var sawRunning = false
            downloads.state(model).collect { d ->
                if (d?.state is DownloadState.Downloading || d?.state == DownloadState.Verifying) sawRunning = true
                _state.update { it.copy(download = d?.state?.takeIf { s -> s != DownloadState.Done }, downloadWaiting = d?.waiting == true) }
                d?.error?.let { e -> _state.update { it.copy(error = "Download: $e") } }
                if (d?.state == DownloadState.Done && sawRunning) {
                    sawRunning = false
                    refreshProviders()
                    local.warmUp()
                    _state.update { it.copy(backend = local.backendName) }
                }
            }
        }
        viewModelScope.launch {
            downloads.state(ModelCatalog.EMBEDDING_GEMMA_2).collect { d ->
                _state.update { it.copy(embedderDownload = d?.state?.takeIf { s -> s != DownloadState.Done }) }
                if (d?.state == DownloadState.Done && !_state.value.embedderReady) {
                    _state.update { it.copy(embedderReady = embedder.ready()) }
                    brain.reembed()
                }
            }
        }
    }

    fun refreshProviders() = viewModelScope.launch {
        val rows = llm.statuses().map { (p, s) -> ProviderRow(p.displayName, s, p.leavesDevice) }
        _state.update { it.copy(providers = rows, backend = local.backendName, embedderReady = embedder.ready()) }
    }

    fun setAllowClaude(allow: Boolean) = _state.update { it.copy(allowClaude = allow) }

    fun send(text: String) {
        val question = text.trim()
        if (question.isEmpty() || _state.value.busy) return
        _state.update { it.copy(messages = it.messages + LlmMessage(io.github.sebbejohansson.yggdrasil.llm.LlmRole.USER, question), pending = "", error = null, learned = emptyList()) }
        val privacy = if (_state.value.allowClaude) Privacy.MAY_LEAVE_DEVICE else Privacy.ON_DEVICE_ONLY
        val machineId = settings.answeredBy
        if (machineId != null && machines != null) {
            sendToMachine(question, privacy, machineId, machines)
            return
        }

        generation = viewModelScope.launch {
            var answer = ""
            try {
                val request = chat.ask(question, privacy)
                _state.update { it.copy(conversationId = chat.conversationId) }
                llm.stream(request).collect { delta ->
                    answer += delta
                    _state.update { it.copy(pending = answer) }
                }
                chat.answered(answer)
                showChat()
                _state.update { it.copy(backend = local.backendName) }
                learn(question)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // A stopped answer stays in the chat, so the next message has the same history.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { chat.answered(answer) }
                showChat()
                throw e
            } catch (e: Exception) {
                chat.answered(answer)
                showChat()
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /**
     * The message goes to a machine's Norn, which answers it there with its own
     * memory, inbox and models. The chat is still kept on the phone, so it is
     * in the Chats list; its session there is this chat's, so the conversation
     * goes on. Nothing is learned on the phone from it: that machine does.
     */
    private fun sendToMachine(question: String, privacy: Privacy, machineId: String, machines: io.github.sebbejohansson.yggdrasil.nodes.MachineService) {
        generation = viewModelScope.launch {
            var answer = ""
            try {
                chat.ask(question, privacy)
                _state.update { it.copy(conversationId = chat.conversationId) }
                val session = NornChat.session(chat.conversationId ?: 0)
                answer = machines.askNorn(machineId, question, session)
                chat.answered(answer)
                showChat()
            } catch (e: kotlinx.coroutines.CancellationException) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { chat.answered(answer) }
                showChat()
                throw e
            } catch (e: Exception) {
                chat.answered(answer)
                showChat()
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /**
     * The end of the open chat's session on the machine answering it, for the
     * Ask tab's trace; null when this phone answers or there is no chat yet.
     */
    fun traceFetcher(): (suspend (String?) -> io.github.sebbejohansson.yggdrasil.nodes.RemoteTranscript)? {
        val machineId = settings.answeredBy ?: return null
        val id = chat.conversationId ?: return null
        val m = machines ?: return null
        return { since -> m.transcript(machineId, NornChat.session(id), null, 400_000, since) }
    }

    /** "Make goal" on an answer: the machine drafts and creates it; [ChatUiState.goalNote] says what happened. */
    fun makeGoal(answer: String) {
        val machineId = settings.answeredBy ?: return
        val m = machines ?: return
        val session = NornChat.session(chat.conversationId ?: 0)
        _state.update { it.copy(goalNote = "Making a goal from that answer…") }
        viewModelScope.launch { _state.update { it.copy(goalNote = m.makeGoal(machineId, answer, session)) } }
    }

    /** Who answers: this phone (null) or a machine; with the machines that could, for Settings → Assistant. */
    fun answeredBy(): String? = settings.answeredBy
    fun answerers(): List<io.github.sebbejohansson.yggdrasil.nodes.Machine> {
        val chosen = settings.answeredBy
        val list = machines?.withNorn().orEmpty()
        val kept = machines?.machines().orEmpty().filter { it.id == chosen && list.none { m -> m.id == chosen } }
        return list + kept
    }
    fun setAnsweredBy(id: String?) {
        settings.answeredBy = id
        _state.update { it.copy(answeredBy = id?.let { m -> machines?.machines()?.firstOrNull { it.id == m }?.label }) }
    }
    suspend fun refreshMachines() { machines?.refresh() }

    /** After the answer, on the side: facts from your words, never the answer's. */
    private fun learn(question: String) {
        if (!settings.learning) return
        viewModelScope.launch {
            val learned = chat.learnFrom(question)
            if (learned.isNotEmpty()) _state.update { it.copy(learned = learned.map { m -> m.text }) }
        }
    }

    fun stop() {
        generation?.cancel()
    }

    fun newChat() {
        stop()
        chat.startNew()
        showChat()
        _state.update { it.copy(error = null, learned = emptyList(), goalNote = null) }
    }

    /** The list of chats, read again (opening the Chats page). */
    fun refreshChats() = viewModelScope.launch { _state.update { it.copy(conversations = chat.conversations()) } }

    fun openChat(id: Long) = viewModelScope.launch {
        stop()
        chat.open(id)
        showChat()
    }

    fun pinChat(id: Long, pinned: Boolean) = viewModelScope.launch {
        chat.setPinned(id, pinned)
        _state.update { it.copy(conversations = chat.conversations()) }
    }

    fun deleteChat(id: Long) = viewModelScope.launch {
        chat.delete(id)
        showChat()
    }

    fun remember(text: String) = viewModelScope.launch { brain.remember(text) }
    fun forget(m: Memory) = viewModelScope.launch { brain.forget(m.id) }

    /** Names go to Claude as they are for [hours] (at most 2), or are swapped again with 0. */
    fun sendNamesFor(hours: Int) {
        val until = if (hours <= 0) 0L else System.currentTimeMillis() + hours.coerceAtMost(2) * 3_600_000L
        settings.namesOffUntil = until
        _state.update { it.copy(namesOffUntil = until) }
    }

    fun setLearning(on: Boolean) {
        settings.learning = on
        _state.update { it.copy(learning = on) }
    }

    /** Starts the model download in the background; it goes on when you leave the app. */
    fun downloadModel() = downloads.start(model)

    /** EmbeddingGemma, so memories are found by meaning; once in, the old ones get vectors too. */
    fun downloadEmbedder() = downloads.start(ModelCatalog.EMBEDDING_GEMMA_2)

    private fun showChat() {
        _state.update {
            it.copy(
                messages = chat.lines.map { l -> LlmMessage(l.role, l.shown) },
                pending = null,
                conversationId = chat.conversationId,
            )
        }
        viewModelScope.launch { _state.update { it.copy(conversations = chat.conversations()) } }
        refreshUsage()
    }

    /**
     * The open chat's usage: from the machine's Sindri when a machine answers
     * the Ask tab (its Norn's calls, and the phone's own once sent there),
     * else from the phone's own table; the phone's table too when that
     * machine's Sindri has no usage to give.
     */
    private fun refreshUsage() = viewModelScope.launch {
        val id = chat.conversationId
        if (id == null) {
            _state.update { it.copy(usage = null, usageFrom = null) }
            return@launch
        }
        val session = NornChat.session(id)
        val machineId = settings.answeredBy
        val fromMachine = if (machineId != null && machines != null) machines.on(machineId) { it.usage(session = session) }.getOrNull() else null
        val (report, from) = if (fromMachine != null) {
            fromMachine to "${machines?.machines()?.firstOrNull { it.id == machineId }?.label ?: machineId}'s Sindri"
        } else {
            val rows = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { usage?.forSession(session) }.getOrNull() }.orEmpty()
            io.github.sebbejohansson.yggdrasil.nodes.Usage.local(rows) to "this phone"
        }
        if (chat.conversationId == id) _state.update { it.copy(usage = report.takeIf { r -> r.total.calls > 0 }, usageFrom = from) }
    }

    private suspend fun refreshMemory() {
        _state.update { it.copy(memories = brain.memories(), embedderReady = embedder.ready()) }
    }

    companion object {
        fun factory(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ChatViewModel(c.llm, c.localLlm, c.defaultModel, c.modelDownloads, c.nornChat, c.brain, c.embedder, c.nornSettings, c.machines, c.usage)
            }
        }
    }
}
