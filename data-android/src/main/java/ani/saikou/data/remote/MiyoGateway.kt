package ani.saikou.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.CertificatePinner
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val HOST = "161.35.93.33"

internal class GatewayReply(
    val status: Int,
    val body: JsonObject,
)

internal fun interface Gateway {
    fun request(
        path: String,
        token: String?,
        body: JsonObject?,
    ): GatewayReply
}

/** A separate client keeps account credentials out of shared interceptors and logs. */
private class HttpsGateway : Gateway {
    private val client =
        OkHttpClient
            .Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(32, TimeUnit.SECONDS)
            .readTimeout(29, TimeUnit.SECONDS)
            .certificatePinner(
                CertificatePinner
                    .Builder()
                    .add(HOST, "sha256/KINaMFg3qS1wr2jVh02jtUZGXjP+XXIUO+LXmSMPot8=")
                    .build(),
            ).build()

    override fun request(
        path: String,
        token: String?,
        body: JsonObject?,
    ): GatewayReply {
        val request = Request.Builder().url("https://$HOST/$path")
        if (token != null) request.header("Authorization", "Bearer $token")
        if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
        client.newCall(request.build()).execute().use { response ->
            val json =
                if (response.isSuccessful) {
                    Json.parseToJsonElement(response.peekBody(32768).string()).jsonObject
                } else {
                    buildJsonObject {}
                }
            return GatewayReply(response.code, json)
        }
    }
}

class MiyoGateway internal constructor(
    private val gateway: Gateway,
    private val tokenProvider: () -> String?,
) {
    constructor(tokenProvider: () -> String?) : this(HttpsGateway(), tokenProvider)

    private class Session(
        val owner: ByteArray,
        val bearer: String,
        val expires: Long,
    )

    private var session: Session? = null
    private val lock = Mutex()

    internal suspend fun isAvailable(): Boolean =
        withContext(Dispatchers.IO) {
            try {
                !tokenProvider().isNullOrBlank() &&
                    gateway
                        .request("health", null, null)
                        .body["enabled"]
                        ?.jsonPrimitive
                        ?.booleanOrNull == true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }

    internal suspend fun send(
        path: String,
        payload: JsonObject,
    ): GatewayReply =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    val account = tokenProvider()
                    if (account.isNullOrBlank()) {
                        session = null
                        return@withLock failure(401)
                    }
                    val owner = MessageDigest.getInstance("SHA-256").digest(account.toByteArray())
                    val now = System.nanoTime()
                    var current = session
                    if (current == null || !current.owner.contentEquals(owner) || now >= current.expires) {
                        session = null
                        val auth = gateway.request("v1/session", account, buildJsonObject {})
                        if (auth.status != 200) return@withLock auth
                        val token = auth.body["session"]?.jsonPrimitive?.content ?: return@withLock failure(503)
                        if (!token.matches(Regex("[A-Za-z0-9_-]{43}"))) return@withLock failure(503)
                        current = Session(owner, token, now + TimeUnit.MINUTES.toNanos(14))
                        session = current
                    }
                    if (tokenProvider() != account) {
                        session = null
                        return@withLock failure(401)
                    }
                    val result = gateway.request(path, current.bearer, payload)
                    if (result.status == 401) session = null
                    result
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failure(503)
                }
            }
        }

    private fun failure(status: Int) = GatewayReply(status, buildJsonObject {})
}
