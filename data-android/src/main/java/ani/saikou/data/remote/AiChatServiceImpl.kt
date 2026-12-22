package ani.saikou.data.remote

import ani.saikou.domain.model.ChatMessage
import ani.saikou.domain.source.AiChatService
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

private const val UNAVAILABLE = "Miyo AI is currently unavailable."
private const val LOGIN = "Sign in to AniList again to use Miyo AI."
private const val SHORTEN = "Please shorten your message and try again."

class AiChatServiceImpl(
    private val client: MiyoGateway,
) : AiChatService {
    override suspend fun isAvailable(): Boolean = client.isAvailable()

    override suspend fun chat(messages: List<ChatMessage>): String {
        if (messages.lastOrNull()?.role != "user") return "Enter a message first."
        val turns =
            messages
                .takeLast(5)
                .map {
                    buildJsonObject {
                        put("role", it.role)
                        put("content", it.content)
                    }
                }.toMutableList()
        while (turns.size > 2 && JsonArray(turns).toString().encodeToByteArray().size > 1450) {
            turns.subList(0, 2).clear()
        }
        if (JsonArray(turns).toString().encodeToByteArray().size > 1450) return SHORTEN
        return send(
            "v1/chat",
            buildJsonObject {
                put("id", requestId())
                put("messages", JsonArray(turns))
            },
        )
    }

    override suspend fun recap(
        title: String,
        unit: String,
        progress: Int,
    ): String =
        send(
            "v1/recap",
            buildJsonObject {
                put("id", requestId())
                put("title", title)
                put("unit", unit)
                put("progress", progress)
            },
        )

    private fun requestId() = UUID.randomUUID().toString().replace("-", "")

    private suspend fun send(
        path: String,
        payload: JsonObject,
    ): String {
        val result = client.send(path, payload)
        if (result.status != 200) return errorMessage(result.status)
        return result.body["reply"]?.jsonPrimitive?.content ?: UNAVAILABLE
    }

    private fun errorMessage(status: Int): String =
        when (status) {
            401 -> LOGIN
            413 -> SHORTEN
            429 -> "Miyo AI has reached a usage limit. Please try again later."
            else -> UNAVAILABLE
        }
}
