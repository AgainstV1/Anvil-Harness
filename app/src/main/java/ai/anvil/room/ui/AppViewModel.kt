package ai.anvil.room.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ai.anvil.room.data.Store
import ai.anvil.room.engine.appendMsg
import ai.anvil.room.engine.members
import ai.anvil.room.engine.renderTranscript
import ai.anvil.room.engine.room
import ai.anvil.room.engine.updateMsg
import ai.anvil.room.engine.withRoom
import ai.anvil.room.model.AppState
import ai.anvil.room.model.Bot
import ai.anvil.room.model.Msg
import ai.anvil.room.model.Room
import ai.anvil.room.model.Settings
import ai.anvil.room.model.defaultState
import ai.anvil.room.net.LlmClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = Store(app)
    private val llm = LlmClient()

    /** Guards read-modify-write of [state] while several replies stream at once. */
    private val stateLock = ReentrantLock()

    var state by mutableStateOf(AppState())
        private set
    var loaded by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var speakingIds by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Which bots are switched on per room. Defaults to the whole room. */
    private val selection = mutableStateMapOf<String, Set<String>>()

    init {
        viewModelScope.launch {
            val loadedState = withContext(Dispatchers.IO) { store.load() }
            state = loadedState
            loaded = true
        }
    }

    private fun commit(next: AppState) {
        state = next
        viewModelScope.launch { withContext(Dispatchers.IO) { store.save(next) } }
    }

    // ---- selection ---------------------------------------------------------

    fun selectedFor(room: Room): Set<String> =
        selection[room.id] ?: room.memberIds.toSet()

    fun toggleBot(room: Room, botId: String) {
        val current = selectedFor(room).toMutableSet()
        if (!current.remove(botId)) current.add(botId)
        selection[room.id] = current
    }

    fun setAllSelected(room: Room, all: Boolean) {
        selection[room.id] = if (all) room.memberIds.toSet() else emptySet()
    }

    // ---- settings ----------------------------------------------------------

    fun updateSettings(settings: Settings) = commit(state.copy(settings = settings))

    // ---- bots --------------------------------------------------------------

    fun newBot() = Bot(id = UUID.randomUUID().toString(), name = "New bot")

    fun upsertBot(bot: Bot) {
        val exists = state.bots.any { it.id == bot.id }
        val bots = if (exists) {
            state.bots.map { if (it.id == bot.id) bot else it }
        } else {
            state.bots + bot
        }
        commit(state.copy(bots = bots))
    }

    fun deleteBot(id: String) {
        selection.replaceAll { _, ids -> ids - id }
        commit(
            state.copy(
                bots = state.bots.filter { it.id != id },
                rooms = state.rooms.map { it.copy(memberIds = it.memberIds - id) },
            )
        )
    }

    // ---- rooms -------------------------------------------------------------

    fun newRoom() = Room(id = UUID.randomUUID().toString(), name = "New room")

    fun upsertRoom(room: Room) {
        val exists = state.rooms.any { it.id == room.id }
        commit(
            if (exists) state.withRoom(room) else state.copy(rooms = state.rooms + room)
        )
    }

    fun deleteRoom(id: String) {
        selection.remove(id)
        commit(state.copy(rooms = state.rooms.filter { it.id != id }))
    }

    // ---- the meeting -------------------------------------------------------

    /**
     * Every chosen bot answers at the same time, each from the same transcript.
     * They do not wait for each other, so a room of four replies in the time of
     * one slow reply rather than four.
     */
    fun send(roomId: String, raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy) return
        val current = state.room(roomId) ?: return

        val chosen = selectedFor(current)
        val speakers = state.members(current).filter { it.id in chosen }
        if (speakers.isEmpty()) return

        val userMsg = Msg(
            id = UUID.randomUUID().toString(),
            authorId = null,
            authorName = "You",
            text = text,
            ts = System.currentTimeMillis(),
        )
        commit(state.appendMsg(roomId, userMsg))

        // Snapshot once: parallel replies all answer the same moment.
        val settings = state.settings
        val roster = state.bots
        val transcript = renderTranscript(state.room(roomId)?.messages.orEmpty())

        busy = true
        speakingIds = speakers.map { it.id }.toSet()

        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    coroutineScope {
                        speakers.map { bot ->
                            async {
                                val placeholder = Msg(
                                    id = UUID.randomUUID().toString(),
                                    authorId = bot.id,
                                    authorName = bot.name,
                                    color = bot.color,
                                    text = "",
                                    ts = System.currentTimeMillis(),
                                )
                                stateLock.withLock { state = state.appendMsg(roomId, placeholder) }

                                try {
                                    llm.streamReply(settings, bot, roster, transcript) { delta ->
                                        stateLock.withLock {
                                            state = state.updateMsg(roomId, placeholder.id) {
                                                it.copy(text = it.text + delta)
                                            }
                                        }
                                    }
                                } catch (e: Exception) {
                                    val reason = e.message ?: "request failed"
                                    stateLock.withLock {
                                        state = state.updateMsg(roomId, placeholder.id) {
                                            it.copy(text = reason, error = true)
                                        }
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }
            } finally {
                speakingIds = emptySet()
                busy = false
            }
        }
    }
}
