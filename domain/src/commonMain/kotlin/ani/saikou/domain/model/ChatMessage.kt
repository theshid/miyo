package ani.saikou.domain.model

/** A visible conversational turn. Only user and assistant roles leave the device. */
data class ChatMessage(
    val role: String,
    val content: String,
)
