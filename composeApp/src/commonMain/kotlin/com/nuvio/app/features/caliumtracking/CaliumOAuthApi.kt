package com.nuvio.app.features.caliumtracking

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Calium mobile OAuth start/exchange.
 *
 * The Calium backend owns the provider callback:
 * `GET /api/auth/oauth/{provider}/callback` is fixed server-side and marks the transaction
 * `ready`. For `platform=mobile` the session cookie is not usable by the app, so completion is
 * the verifier-bound `POST /api/auth/oauth/exchange` poll. No app deep link or custom scheme is
 * registered; [CaliumOAuthFlow] only opens the returned authorization URL and polls.
 *
 * The verifier and any returned bearer/reauth token never enter a log line or a URL.
 */

internal class CaliumOAuthStart(
    val provider: CaliumTrackingProvider,
    val intent: CaliumTrackingIntent,
    val authorizationUrl: String,
    val transactionId: String,
    val expiresAt: String? = null,
) {
    override fun toString(): String =
        "CaliumOAuthStart(provider=${provider.wireValue}, intent=${intent.wireValue}, " +
            "transactionId=$transactionId, authorizationUrl=<redacted>)"
}

internal class CaliumOAuthTransaction(
    val start: CaliumOAuthStart,
    internal val verifier: String,
) {
    val provider: CaliumTrackingProvider get() = start.provider
    val intent: CaliumTrackingIntent get() = start.intent
    val authorizationUrl: String get() = start.authorizationUrl
    val transactionId: String get() = start.transactionId

    override fun toString(): String =
        "CaliumOAuthTransaction(provider=${provider.wireValue}, intent=${intent.wireValue}, " +
            "transactionId=$transactionId, verifier=<redacted>)"
}

internal class CaliumOAuthSession(
    internal val token: String,
    val user: CaliumOAuthUser,
) {
    override fun toString(): String =
        "CaliumOAuthSession(token=<redacted>, user=${user.username})"
}

internal class CaliumReauthProof internal constructor(
    internal val reauthToken: String,
) {
    override fun toString(): String = "CaliumReauthProof(reauthToken=<redacted>)"
}

@Serializable
internal data class CaliumOAuthUser(
    val id: String,
    val username: String = "",
    val email: String? = null,
    val displayName: String? = null,
    val avatarUrl: String? = null,
)

internal sealed interface CaliumOAuthExchangeResult {
    data object Pending : CaliumOAuthExchangeResult
    data object Cancelled : CaliumOAuthExchangeResult
    data class Linked(val provider: CaliumTrackingProvider) : CaliumOAuthExchangeResult
    class Reauthenticated internal constructor(
        internal val proof: CaliumReauthProof,
    ) : CaliumOAuthExchangeResult {
        override fun toString(): String =
            "Reauthenticated(providerProof=<redacted>)"
    }

    class SignedIn internal constructor(
        val session: CaliumOAuthSession,
    ) : CaliumOAuthExchangeResult {
        override fun toString(): String = "SignedIn(session=$session)"
    }
}

internal data class CaliumOAuthPollPolicy(
    val maxAttempts: Int = 120,
    val intervalMs: Long = 1_500L,
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts must be at least 1" }
        require(intervalMs >= 0L) { "intervalMs must not be negative" }
    }
}

internal class CaliumOAuthApi(
    private val transport: CaliumTrackingTransport,
) {
    suspend fun start(
        provider: CaliumTrackingProvider,
        intent: CaliumTrackingIntent,
        challenge: String,
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumOAuthStart {
        if (challenge.length != 43 || challenge.any { it !in PKCE_CHALLENGE_CHARS }) {
            throw invalidTrackingRequest("challenge must be a 43-character base64url value")
        }
        val body = buildJsonObject {
            put("intent", intent.wireValue)
            put("platform", "mobile")
            put("challenge", challenge)
        }.toString()
        val response = call(CaliumTrackingPaths.oauthStart(provider), body, fence)
        ensureSuccess(response)
        val wire = decode<CaliumOAuthStartWire>(response)
        if (wire.authorizationUrl.isBlank() || wire.transactionId.isBlank()) {
            throw invalidOAuthResponse(response.status)
        }
        validateCaliumAuthorizationUrl(wire.authorizationUrl, provider, response.status)
        return CaliumOAuthStart(
            provider = provider,
            intent = intent,
            authorizationUrl = wire.authorizationUrl,
            transactionId = wire.transactionId,
            expiresAt = wire.expiresAt,
        )
    }

    suspend fun exchange(
        transaction: CaliumOAuthTransaction,
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumOAuthExchangeResult {
        if (transaction.transactionId.isBlank()) {
            throw invalidTrackingRequest("transactionId must not be blank")
        }
        if (!isValidCaliumPkceVerifier(transaction.verifier)) {
            throw invalidTrackingRequest("verifier must be 43-128 unreserved characters")
        }
        val body = buildJsonObject {
            put("transactionId", transaction.transactionId)
            put("verifier", transaction.verifier)
        }.toString()
        val response = call(CaliumTrackingPaths.OAUTH_EXCHANGE, body, fence)
        if (response.status !in 200..299) throw trackingError(response)
        return decodeExchange(response, transaction.provider)
    }

    /** Best-effort cancellation of an abandoned transaction; never throws. */
    suspend fun cancel(
        transaction: CaliumOAuthTransaction,
        fence: CaliumTrackingSessionFence? = null,
    ): Boolean = try {
        val body = buildJsonObject {
            put("transactionId", transaction.transactionId)
            put("verifier", transaction.verifier)
            put("cancel", true)
        }.toString()
        val response = call(CaliumTrackingPaths.OAUTH_EXCHANGE, body, fence)
        response.status in 200..299
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Throwable) {
        false
    }

    private fun decodeExchange(
        response: CaliumTrackingHttpResponse,
        provider: CaliumTrackingProvider,
    ): CaliumOAuthExchangeResult {
        val wire = decode<CaliumOAuthExchangeWire>(response)
        wire.error?.takeIf { it.isNotBlank() }?.let { error ->
            val code = CaliumTrackingErrorCode.fromWire(error)
                ?: CaliumTrackingErrorCode.AUTHORIZATION_FAILED
            throw CaliumTrackingException(code, response.status)
        }
        if (wire.pending == true) return CaliumOAuthExchangeResult.Pending
        if (wire.cancelled == true) return CaliumOAuthExchangeResult.Cancelled
        if (wire.linked == true) {
            return CaliumOAuthExchangeResult.Linked(provider = provider)
        }
        if (wire.reauthenticated == true && !wire.reauthToken.isNullOrBlank()) {
            return CaliumOAuthExchangeResult.Reauthenticated(
                proof = CaliumReauthProof(wire.reauthToken),
            )
        }
        if (wire.success == true && !wire.token.isNullOrBlank() && wire.user != null) {
            return CaliumOAuthExchangeResult.SignedIn(
                session = CaliumOAuthSession(token = wire.token, user = wire.user),
            )
        }
        throw invalidOAuthResponse(response.status)
    }

    private suspend fun call(
        path: String,
        body: String,
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumTrackingHttpResponse = try {
        if (fence != null) {
            transport.executeFenced(
                method = CaliumTrackingHttpMethod.Post,
                path = path,
                body = body,
                fence = fence,
            )
        } else {
            transport.execute(method = CaliumTrackingHttpMethod.Post, path = path, body = body)
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: CaliumTrackingException) {
        throw error
    } catch (error: Throwable) {
        throw CaliumTrackingException(
            code = CaliumTrackingErrorCode.NETWORK,
            message = error.message?.takeIf { it.isNotBlank() } ?: "Calium OAuth request failed.",
            cause = error,
        )
    }

    private fun ensureSuccess(response: CaliumTrackingHttpResponse) {
        if (response.status !in 200..299) throw trackingError(response)
    }

    private fun trackingError(response: CaliumTrackingHttpResponse): CaliumTrackingException {
        val wire = runCatching {
            caliumTrackingJson.decodeFromString<CaliumTrackingErrorWire>(response.body).error
        }.getOrNull()
        val code = CaliumTrackingErrorCode.fromWire(wire)
            ?: when (response.status) {
                400 -> CaliumTrackingErrorCode.INVALID_REQUEST
                401 -> CaliumTrackingErrorCode.UNAUTHORIZED
                403 -> CaliumTrackingErrorCode.INVALID_TRANSACTION
                404 -> CaliumTrackingErrorCode.NOT_FOUND
                409 -> CaliumTrackingErrorCode.ALREADY_CONSUMED
                410 -> CaliumTrackingErrorCode.EXPIRED
                429 -> CaliumTrackingErrorCode.RATE_LIMITED
                503 -> CaliumTrackingErrorCode.NOT_CONFIGURED
                else -> CaliumTrackingErrorCode.UNKNOWN
            }
        return CaliumTrackingException(code = code, status = response.status)
    }

    private inline fun <reified T> decode(response: CaliumTrackingHttpResponse): T = try {
        caliumTrackingJson.decodeFromString<T>(response.body)
    } catch (error: Throwable) {
        throw invalidOAuthResponse(response.status, error)
    }

    private fun invalidOAuthResponse(
        status: Int,
        cause: Throwable? = null,
    ): CaliumTrackingException = CaliumTrackingException(
        code = CaliumTrackingErrorCode.INVALID_RESPONSE,
        status = status,
        message = "Calium OAuth response could not be decoded.",
        cause = cause,
    )

    @Serializable
    private data class CaliumOAuthStartWire(
        val authorizationUrl: String = "",
        val transactionId: String = "",
        val expiresAt: String? = null,
    )

    @Serializable
    private data class CaliumOAuthExchangeWire(
        val pending: Boolean? = null,
        val success: Boolean? = null,
        val token: String? = null,
        val user: CaliumOAuthUser? = null,
        val linked: Boolean? = null,
        val reauthenticated: Boolean? = null,
        val reauthToken: String? = null,
        val cancelled: Boolean? = null,
        val error: String? = null,
    )
}

/**
 * Stable callback seam: [openAuthorizationUrl] is invoked once with the backend-issued URL and
 * must return whether the browser was opened. Polling the exchange — not a deep link — is the
 * completion signal, matching the Flutter client and the backend's `platform=mobile` contract.
 */
internal class CaliumOAuthFlow(
    private val api: CaliumOAuthApi,
    private val pollPolicy: CaliumOAuthPollPolicy = CaliumOAuthPollPolicy(),
    private val delayForPoll: suspend (Long) -> Unit = { delay(it) },
    private val pkce: () -> CaliumPkceMaterial = ::generateCaliumPkceMaterial,
) {
    suspend fun begin(
        provider: CaliumTrackingProvider,
        intent: CaliumTrackingIntent,
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumTrackingResult<CaliumOAuthTransaction> = flowCatching {
        val material = pkce()
        val start = api.start(
            provider = provider,
            intent = intent,
            challenge = material.challenge,
            fence = fence,
        )
        CaliumOAuthTransaction(start = start, verifier = material.verifier)
    }

    suspend fun login(
        provider: CaliumTrackingProvider,
        openAuthorizationUrl: suspend (String) -> Boolean,
    ): CaliumTrackingResult<CaliumOAuthSession> = flowCatching {
        val transaction = startAndOpen(
            provider = provider,
            intent = CaliumTrackingIntent.LOGIN,
            openAuthorizationUrl = openAuthorizationUrl,
        )
        when (val result = awaitExchange(transaction)) {
            is CaliumOAuthExchangeResult.SignedIn -> result.session
            CaliumOAuthExchangeResult.Cancelled -> throw CaliumTrackingException(
                CaliumTrackingErrorCode.CANCELLED,
            )
            else -> throw CaliumTrackingException(CaliumTrackingErrorCode.INVALID_RESPONSE)
        }
    }

    suspend fun link(
        provider: CaliumTrackingProvider,
        fence: CaliumTrackingSessionFence? = null,
        openAuthorizationUrl: suspend (String) -> Boolean,
    ): CaliumTrackingResult<Unit> = flowCatching {
        val transaction = startAndOpen(
            provider = provider,
            intent = CaliumTrackingIntent.LINK,
            fence = fence,
            openAuthorizationUrl = openAuthorizationUrl,
        )
        when (awaitExchange(transaction, fence)) {
            is CaliumOAuthExchangeResult.Linked -> Unit
            CaliumOAuthExchangeResult.Cancelled -> throw CaliumTrackingException(
                CaliumTrackingErrorCode.CANCELLED,
            )
            else -> throw CaliumTrackingException(CaliumTrackingErrorCode.INVALID_RESPONSE)
        }
    }

    suspend fun reauthenticate(
        provider: CaliumTrackingProvider,
        fence: CaliumTrackingSessionFence? = null,
        openAuthorizationUrl: suspend (String) -> Boolean,
    ): CaliumTrackingResult<CaliumReauthProof> = flowCatching {
        val transaction = startAndOpen(
            provider = provider,
            intent = CaliumTrackingIntent.REAUTH,
            fence = fence,
            openAuthorizationUrl = openAuthorizationUrl,
        )
        when (val result = awaitExchange(transaction, fence)) {
            is CaliumOAuthExchangeResult.Reauthenticated -> result.proof
            CaliumOAuthExchangeResult.Cancelled -> throw CaliumTrackingException(
                CaliumTrackingErrorCode.CANCELLED,
            )
            else -> throw CaliumTrackingException(CaliumTrackingErrorCode.INVALID_RESPONSE)
        }
    }

    suspend fun awaitExchange(
        transaction: CaliumOAuthTransaction,
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumOAuthExchangeResult {
        repeat(pollPolicy.maxAttempts) { attempt ->
            when (val result = api.exchange(transaction, fence)) {
                CaliumOAuthExchangeResult.Pending -> {
                    if (attempt == pollPolicy.maxAttempts - 1) {
                        throw CaliumTrackingException(CaliumTrackingErrorCode.TIMEOUT)
                    }
                    delayForPoll(pollPolicy.intervalMs)
                }
                else -> return result
            }
        }
        throw CaliumTrackingException(CaliumTrackingErrorCode.TIMEOUT)
    }

    private suspend fun startAndOpen(
        provider: CaliumTrackingProvider,
        intent: CaliumTrackingIntent,
        fence: CaliumTrackingSessionFence? = null,
        openAuthorizationUrl: suspend (String) -> Boolean,
    ): CaliumOAuthTransaction {
        val transaction = when (val started = begin(provider, intent, fence)) {
            is CaliumTrackingResult.Success -> started.value
            is CaliumTrackingResult.Failure -> throw started.error
        }
        val opened = try {
            openAuthorizationUrl(transaction.authorizationUrl)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            api.cancel(transaction, fence)
            throw CaliumTrackingException(
                code = CaliumTrackingErrorCode.NETWORK,
                message = error.message?.takeIf { it.isNotBlank() }
                    ?: "The authorization page could not be opened.",
                cause = error,
            )
        }
        if (!opened) {
            api.cancel(transaction, fence)
            throw CaliumTrackingException(
                code = CaliumTrackingErrorCode.NETWORK,
                message = "The authorization page could not be opened.",
            )
        }
        return transaction
    }

    private suspend fun <T> flowCatching(block: suspend () -> T): CaliumTrackingResult<T> = try {
        CaliumTrackingResult.Success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: CaliumTrackingException) {
        CaliumTrackingResult.Failure(error)
    } catch (error: Throwable) {
        CaliumTrackingResult.Failure(
            CaliumTrackingException(
                code = CaliumTrackingErrorCode.NETWORK,
                message = error.message?.takeIf { it.isNotBlank() }
                    ?: "Calium tracking request failed.",
                cause = error,
            ),
        )
    }
}

private fun validateCaliumAuthorizationUrl(
    raw: String,
    provider: CaliumTrackingProvider,
    status: Int,
) {
    val invalid = CaliumTrackingException(
        code = CaliumTrackingErrorCode.INVALID_RESPONSE,
        status = status,
        message = "Calium returned an invalid authorization URL.",
    )
    if (raw.any { it.isWhitespace() || it.code < 0x20 }) throw invalid
    val scheme = raw.substringBefore("://", missingDelimiterValue = "")
    val remainder = raw.substringAfter("://", missingDelimiterValue = "")
    val authority = remainder.substringBefore('/')
    if ('@' in authority || '\\' in raw) throw invalid
    val host = authority.substringBefore(':').lowercase()
    if (host.isBlank()) throw invalid
    val providerHosts = when (provider) {
        CaliumTrackingProvider.ANILIST -> setOf("anilist.co", "www.anilist.co")
        CaliumTrackingProvider.MAL -> setOf("myanimelist.net", "www.myanimelist.net")
    }
    val localHosts = setOf("localhost", "127.0.0.1", "10.0.2.2")
    when (scheme) {
        "https" -> if (host !in providerHosts && host !in localHosts) throw invalid
        // The local Next fixture builds its authorize URL from a loopback Origin.
        "http" -> if (host !in localHosts) throw invalid
        else -> throw invalid
    }
}

private val PKCE_CHALLENGE_CHARS: Set<Char> =
    (('A'..'Z') + ('a'..'z') + ('0'..'9')).toSet() + setOf('-', '_')
