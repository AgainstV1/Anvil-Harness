package ai.anvil.room.model

import kotlinx.serialization.Serializable

@Serializable
data class Bot(
    val id: String,
    val name: String,
    /** Personality, job, speaking style. This is the bot's system prompt body. */
    val personality: String = "",
    /** ARGB hex like "#7C4DFF". Used for the avatar dot. */
    val color: String = "#007AFF",
    /** Per-bot model override. Blank means use the app default. */
    val model: String = "",
    val temperature: Float = 0.8f,
)

@Serializable
data class Msg(
    val id: String,
    /** null means the human wrote it. */
    val authorId: String? = null,
    val authorName: String,
    val color: String = "#455A64",
    val text: String = "",
    val ts: Long = 0L,
    val error: Boolean = false,
)

@Serializable
data class Room(
    val id: String,
    val name: String,
    val memberIds: List<String> = emptyList(),
    val messages: List<Msg> = emptyList(),
)

@Serializable
data class Settings(
    /** OpenAI-compatible base URL. Gemini's compat endpoint is the default. */
    val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta/openai",
    val apiKey: String = "",
    val model: String = "gemini-2.0-flash",
)

@Serializable
data class AppState(
    val bots: List<Bot> = emptyList(),
    val rooms: List<Room> = emptyList(),
    val settings: Settings = Settings(),
)

/** A fresh install starts with nothing. You build your own room. */
fun defaultState(): AppState = AppState()
