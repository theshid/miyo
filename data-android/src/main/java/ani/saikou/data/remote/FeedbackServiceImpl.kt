package ani.saikou.data.remote

import ani.saikou.domain.model.FeedbackCategory
import ani.saikou.domain.source.FeedbackService
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

class FeedbackServiceImpl(
    private val client: MiyoGateway,
    private val appVersionName: String,
) : FeedbackService {
    override suspend fun submit(
        category: FeedbackCategory,
        message: String,
    ): Result<Unit> {
        if (message.trim().length !in 10..1500) {
            return Result.failure(IllegalArgumentException("Please write between 10 and 1,500 characters."))
        }
        val response =
            client.send(
                "v1/feedback",
                buildJsonObject {
                    put("id", UUID.randomUUID().toString().replace("-", ""))
                    put("category", category.name)
                    put("message", message.trim())
                    put("version", appVersionName)
                },
            )
        if (response.status == 200 && response.body["sent"]?.jsonPrimitive?.booleanOrNull == true) {
            return Result.success(Unit)
        }
        val reason =
            when (response.status) {
                401 -> "Sign in to AniList to send feedback."
                429 -> "Feedback is limited to one per minute and three per day. Try again later."
                else -> "Couldn’t deliver feedback. Please try again later."
            }
        return Result.failure(IllegalStateException(reason))
    }
}
