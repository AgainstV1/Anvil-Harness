package ai.anvil.room.model

import kotlinx.serialization.Serializable

@Serializable
data class Bot(
    val id: String,
    val name: String,
    /** Personality, job, speaking style. This is the bot's system prompt body. */
    val personality: String = "",
    /** ARGB hex like "#7C4DFF". Used for the avatar chip. */
    val color: String = "#5C6BC0",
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
    /** How many times every member speaks per user message. */
    val rounds: Int = 1,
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

/** Starter roster so a fresh install is not an empty screen. */
fun defaultState(): AppState {
    val bots = listOf(
        Bot(
            id = "bot-skeptic",
            name = "Vera",
            color = "#C62828",
            personality = "You are Vera, a hard-nosed sceptic. You hunt for the weakest " +
                "assumption in every proposal and name it plainly. You are not rude, but you " +
                "do not soften a problem to be agreeable. If an idea survives you, it is better for it.",
        ),
        Bot(
            id = "bot-builder",
            name = "Kai",
            color = "#2E7D32",
            personality = "You are Kai, a pragmatic builder. You think in terms of what can " +
                "ship this week, what it costs, and what breaks first. You translate vague ideas " +
                "into concrete steps and you push back on anything that cannot be built.",
        ),
        Bot(
            id = "bot-idealist",
            name = "Noor",
            color = "#1565C0",
            personality = "You are Noor, a long-horizon thinker. You ask what this looks like " +
                "in five years and who it helps or hurts. You are willing to defend an unpopular " +
                "position if the reasoning holds.",
        ),
    )
    val room = Room(
        id = "room-main",
        name = "The Room",
        memberIds = bots.map { it.id },
    )
    return AppState(bots = bots, rooms = listOf(room))
}
