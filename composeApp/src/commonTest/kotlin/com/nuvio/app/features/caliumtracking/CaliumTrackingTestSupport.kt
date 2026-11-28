package com.nuvio.app.features.caliumtracking

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

internal data class RecordedTrackingRequest(
    val method: CaliumTrackingHttpMethod,
    val path: String,
    val body: String?,
) {
    val json: JsonObject get() = caliumTrackingJson.parseToJsonElement(body ?: "{}").jsonObject
}

internal class RecordingTransport(
    private val responder: suspend (
        method: CaliumTrackingHttpMethod,
        path: String,
        body: String?,
    ) -> CaliumTrackingHttpResponse,
) : CaliumTrackingTransport {
    val requests = mutableListOf<RecordedTrackingRequest>()

    override suspend fun execute(
        method: CaliumTrackingHttpMethod,
        path: String,
        body: String?,
    ): CaliumTrackingHttpResponse {
        requests += RecordedTrackingRequest(method = method, path = path, body = body)
        return responder(method, path, body)
    }
}

internal val deterministicPkce = CaliumPkceMaterial(
    verifier = "A".repeat(43),
    challenge = "B".repeat(43),
)

internal fun testRepository(
    transport: CaliumTrackingTransport,
    pollPolicy: CaliumOAuthPollPolicy = CaliumOAuthPollPolicy(
        maxAttempts = 3,
        intervalMs = 10,
    ),
): CaliumTrackingRepository {
    val api = CaliumTrackingApi(transport)
    return CaliumTrackingRepository(
        api = api,
        oauth = CaliumOAuthFlow(
            api = CaliumOAuthApi(transport),
            pollPolicy = pollPolicy,
            delayForPoll = {},
            pkce = { deterministicPkce },
        ),
    )
}
