package ani.saikou.sharedui.screens.ai

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ani.saikou.domain.usecase.ai.IsAiAvailableUseCase
import org.koin.compose.koinInject

/** No account information or paid request leaves the device until the user opts in. */
@Composable
fun AiAccess(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val check = koinInject<IsAiAvailableUseCase>()
    val available by produceState<Boolean?>(null) { value = check() }
    var accepted by remember { mutableStateOf(false) }
    if (accepted && available == true) {
        content()
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Miyo AI") },
        text = {
            Text(
                when (available) {
                    null -> "Checking availability…"
                    false -> "AI is unavailable right now. Sign in to AniList or try again later."
                    true ->
                        "Miyo’s server uses your AniList access token to verify your account. " +
                            "The token grants broad account access. The server discards it after verification.\n\n" +
                            "OpenAI receives recent chat messages or the title and progress for your recap. " +
                            "Your AniList token stays out of AI requests. Limit of 10 requests a day."
                },
            )
        },
        confirmButton = {
            if (available == true) {
                TextButton(onClick = { accepted = true }) { Text("Continue") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
