package ai.anvil.room.engine

import ai.anvil.room.model.AppState
import ai.anvil.room.model.Bot
import ai.anvil.room.model.Msg
import ai.anvil.room.model.Room

/** The shared transcript every bot reads before it speaks. */
fun renderTranscript(messages: List<Msg>): String =
    messages.filter { it.text.isNotBlank() }.joinToString("\n") { m ->
        val who = if (m.authorId == null) "User" else m.authorName
        "$who: ${m.text.trim()}"
    }

fun AppState.room(id: String): Room? = rooms.firstOrNull { it.id == id }

fun AppState.bot(id: String?): Bot? = bots.firstOrNull { it.id == id }

/** The bots actually in a room, in member order, skipping deleted bots. */
fun AppState.members(room: Room): List<Bot> =
    room.memberIds.mapNotNull { id -> bots.firstOrNull { it.id == id } }

fun AppState.withRoom(updated: Room): AppState =
    copy(rooms = rooms.map { if (it.id == updated.id) updated else it })

fun AppState.appendMsg(roomId: String, msg: Msg): AppState {
    val r = room(roomId) ?: return this
    return withRoom(r.copy(messages = r.messages + msg))
}

fun AppState.updateMsg(roomId: String, msgId: String, transform: (Msg) -> Msg): AppState {
    val r = room(roomId) ?: return this
    return withRoom(
        r.copy(messages = r.messages.map { if (it.id == msgId) transform(it) else it })
    )
}
