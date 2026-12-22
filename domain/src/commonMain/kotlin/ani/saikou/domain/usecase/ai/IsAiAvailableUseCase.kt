package ani.saikou.domain.usecase.ai

import ani.saikou.domain.repository.AiChatRepository

class IsAiAvailableUseCase(
    private val repository: AiChatRepository,
) {
    suspend operator fun invoke(): Boolean = repository.isAvailable()
}
