package ai.anvil.room.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ai.anvil.room.data.Store
import ai.anvil.room.engine.appendMsg
import ai.anvil.room.engine.pickSpeakers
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = Store(app)
    private val llm = LlmClient()

    var state by mutableStateOf(AppState())
        private set
    var loaded by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var activeSpeaker by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            val loadedState = withContext(Dispatchers.IO) { store.load() }
            state = if (loadedState.bots.isEmpty() && loadedState.rooms.isEmpty()) {
                defaultState()
            } else {
                loadedState
            }
            loaded = true
        }
    }

    private fun commit(next: AppState) {
        state = next
        viewModelScope.launch { withContext(Dispatchers.IO) { store.save(next) } }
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
        commit(state.copy(rooms = state.rooms.filter { it.id != id }))
    }

    // ---- the meeting -------------------------------------------------------

    fun send(roomId: String, raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy) return
        val current = state.room(roomId) ?: return

        val userMsg = Msg(
            id = UUID.randomUUID().toString(),
            authorId = null,
            authorName = "You",
            text = text,
            ts = System.currentTimeMillis(),
        )
        commit(state.appendMsg(roomId, userMsg))

        val speakers = pickSpeakers(text, current, state.bots)
        if (speakers.isEmpty()) return

        busy = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repeat(current.rounds.coerceIn(1, 5)) {
                        for (bot in speakers) {
                            activeSpeaker = bot.id

                            val placeholder = Msg(
                                id = UUID.randomUUID().toString(),
                                authorId = bot.id,
                                authorName = bot.name,
                                color = bot.color,
                                text = "",
                                ts = System.currentTimeMillis(),
                            )
                            state = state.appendMsg(roomId, placeholder)

                            // Everything said so far, minus the empty placeholder.
                            val transcript = renderTranscript(
                                state.room(roomId)?.messages.orEmpty().dropLast(1)
                            )

                            try {
                                llm.streamReply(state.settings, bot, state.bots, transcript) { delta ->
                                    state = state.updateMsg(roomId, placeholder.id) {
                                        it.copy(text = it.text + delta)
                                    }
                                }
                            } catch (e: Exception) {
                                val reason = e.message ?: "request failed"
                                state = state.updateMsg(roomId, placeholder.id) {
                                    it.copy(text = reason, error = true)
                                }
                            }
                        }
                    }
                }
            } finally {
                activeSpeaker = null
                busy = false
            }
        }
    }
}
