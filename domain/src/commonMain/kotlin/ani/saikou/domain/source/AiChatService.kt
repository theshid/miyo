package ani.saikou.domain.source

import ani.saikou.domain.model.ChatMessage

interface AiChatService {
    suspend fun isAvailable(): Boolean

    suspend fun chat(messages: List<ChatMessage>): String

    suspend fun recap(
        title: String,
        unit: String,
        progress: Int,
    ): String
}
