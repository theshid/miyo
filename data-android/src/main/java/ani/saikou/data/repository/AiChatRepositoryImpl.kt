package ani.saikou.data.repository

import ani.saikou.domain.model.ChatMessage
import ani.saikou.domain.repository.AiChatRepository
import ani.saikou.domain.source.AiChatService

class AiChatRepositoryImpl(
    private val service: AiChatService,
) : AiChatRepository {
    override suspend fun isAvailable(): Boolean = service.isAvailable()

    override suspend fun chat(messages: List<ChatMessage>): String = service.chat(messages)

    override suspend fun recap(
        title: String,
        unit: String,
        progress: Int,
    ): String = service.recap(title, unit, progress)
}
