package ani.saikou.domain.usecase.ai

import ani.saikou.domain.model.Media
import ani.saikou.domain.repository.AiChatRepository

class CatchMeUpUseCase(
    private val repository: AiChatRepository,
) {
    suspend operator fun invoke(media: Media): String {
        val progress = media.userProgress ?: 0
        if (progress <= 0) return "Record your progress first."
        val unit = if (media.type == "MANGA") "chapter" else "episode"
        return repository.recap(media.displayTitle, unit, progress)
    }
}
