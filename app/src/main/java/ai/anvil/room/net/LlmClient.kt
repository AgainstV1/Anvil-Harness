package ai.anvil.room.net

import ai.anvil.room.model.Bot
import ai.anvil.room.model.Settings
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Talks to any OpenAI-compatible /chat/completions endpoint:
 * OpenAI, xAI, OpenRouter, Groq, DeepSeek, Ollama, vLLM, and Gemini's
 * compat endpoint. Streaming only, because watching bots think is the point.
 */
class LlmClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    fun streamReply(
        settings: Settings,
        bot: Bot,
        roster: List<Bot>,
        transcript: String,
        onDelta: (String) -> Unit,
    ): String {
        if (settings.apiKey.isBlank()) {
            throw IllegalStateException("No API key yet. Open Settings and paste one.")
        }
        val model = bot.model.ifBlank { settings.model }
        val url = settings.baseUrl.trimEnd('/') + "/chat/completions"

        val others = roster.filter { it.id != bot.id }.joinToString(", ") { it.name }
        val system = buildString {
            append("You are ").append(bot.name).append(", one participant in a group chat.\n\n")
            append(bot.personality.trim()).append("\n\n")
            append("The other participants are: ")
            append(if (others.isBlank()) "nobody else" else others)
            append(", and the human user.\n\n")
            append("Rules:\n")
            append("- Reply as ").append(bot.name).append(" only. Never write another participant's lines.\n")
            append("- Do not start your reply with your own name.\n")
            append("- Stay under 120 words. Make one clear point and stop.\n")
            append("- Engage with what was just said. Disagree when you disagree.\n")
        }

        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", system))
            put(
                JSONObject().put("role", "user")
                    .put("content", transcript + "\n\nReply now as " + bot.name + ".")
            )
        }

        val payload = JSONObject().apply {
            put("model", model)
            put("messages", messages)
            put("temperature", bot.temperature.toDouble())
            put("stream", true)
        }.toString().toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer " + settings.apiKey)
            .addHeader("Accept", "text/event-stream")
            .post(payload)
            .build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val body = response.body?.string().orEmpty().take(500)
                throw IllegalStateException("HTTP ${response.code}: $body")
            }
            val source = response.body?.source()
                ?: throw IllegalStateException("Empty response body")

            val out = StringBuilder()
            while (true) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val piece = runCatching {
                    JSONObject(data).optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("delta")
                        ?.optString("content")
                        .orEmpty()
                }.getOrDefault("")
                if (piece.isNotEmpty()) {
                    out.append(piece)
                    onDelta(piece)
                }
            }
            return out.toString()
        }
    }
}
