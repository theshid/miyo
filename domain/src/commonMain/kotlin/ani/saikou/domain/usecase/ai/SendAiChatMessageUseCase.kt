package ani.saikou.domain.usecase.ai

import ani.saikou.domain.model.ChatMessage
import ani.saikou.domain.repository.AiChatRepository

class SendAiChatMessageUseCase(
    private val repository: AiChatRepository,
) {
    suspend operator fun invoke(messages: List<ChatMessage>): String = repository.chat(messages)
}
