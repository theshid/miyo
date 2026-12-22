package ani.saikou.data.remote

import ani.saikou.domain.model.ChatMessage
import ani.saikou.domain.model.FeedbackCategory
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChatServiceImplTest {
    private val messages = listOf(ChatMessage("user", "Recap episode 1"))
    private val session = "a".repeat(43)
    private val ok = GatewayReply(200, buildJsonObject { put("reply", "OK") })
    private val authorized = GatewayReply(200, buildJsonObject { put("session", session) })

    private fun serviceFor(
        gateway: Gateway,
        account: () -> String?,
    ) = AiChatServiceImpl(MiyoGateway(gateway, account))

    @Test
    fun `feedback uses a short session and forwards only approved fields`() =
        runTest {
            val gateway =
                Gateway { path, token, body ->
                    if (path == "v1/session") {
                        assertEquals("account", token)
                        authorized
                    } else {
                        assertEquals("v1/feedback", path)
                        assertEquals(session, token)
                        assertEquals(setOf("id", "category", "version", "message"), body?.keys)
                        GatewayReply(200, buildJsonObject { put("sent", true) })
                    }
                }
            val feedback = FeedbackServiceImpl(MiyoGateway(gateway) { "account" }, "1.5.4")
            assertTrue(feedback.submit(FeedbackCategory.BUG, "Chapter list is empty").isSuccess)
            assertTrue(feedback.submit(FeedbackCategory.BUG, "tiny").isFailure)
        }

    @Test
    fun `logged out users send nothing`() =
        runTest {
            val service = serviceFor(Gateway { _, _, _ -> throw AssertionError() }) { null }
            assertFalse(service.isAvailable())
            assertTrue(service.chat(messages).startsWith("Sign in"))
        }

    @Test
    fun `health check contains no identity`() =
        runTest {
            val service =
                serviceFor(
                    Gateway { path, token, body ->
                        assertEquals("health", path)
                        assertEquals(null, token)
                        assertEquals(null, body)
                        GatewayReply(200, buildJsonObject { put("enabled", false) })
                    },
                ) { "account" }
            assertFalse(service.isAvailable())
        }

    @Test
    fun `only account verification receives AniList credentials and sessions change with account`() =
        runTest {
            var owner = "account1"
            var exchanges = 0
            val gateway =
                Gateway { path, token, body ->
                    if (path == "v1/session") {
                        assertEquals(owner, token)
                        assertEquals("{}", body.toString())
                        exchanges++
                        authorized
                    } else {
                        assertEquals(session, token)
                        assertFalse(body.toString().contains(owner))
                        assertFalse(body.toString().contains("model"))
                        if (path == "v1/recap") assertTrue(body.toString().contains("episode"))
                        ok
                    }
                }
            val service = serviceFor(gateway) { owner }
            assertEquals("OK", service.chat(messages))
            assertEquals("OK", service.recap("Pluto", "episode", 1))
            assertEquals(1, exchanges)
            owner = "account2"
            assertEquals("OK", service.chat(messages))
            assertEquals(2, exchanges)
        }

    @Test
    fun `quota errors and expired sessions do not retry paid calls`() =
        runTest {
            var calls = 0
            var auth = 0
            val gateway =
                Gateway { path, _, _ ->
                    if (path == "v1/session") {
                        auth++
                        authorized
                    } else {
                        calls++
                        GatewayReply(if (calls == 1) 401 else 429, buildJsonObject {})
                    }
                }
            val service = serviceFor(gateway) { "account" }
            assertTrue(service.chat(messages).startsWith("Sign in"))
            assertEquals(1, calls)
            assertTrue(service.chat(messages).contains("limit"))
            assertEquals(2, auth)
            assertEquals(2, calls)
        }

    @Test
    fun `oversized unicode prompt is rejected locally`() =
        runTest {
            val service = serviceFor(Gateway { _, _, _ -> throw AssertionError() }) { "account" }
            assertTrue(service.chat(listOf(ChatMessage("user", "字".repeat(600)))).contains("shorten"))
        }
}
