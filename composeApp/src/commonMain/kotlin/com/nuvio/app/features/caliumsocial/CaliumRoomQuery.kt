package com.nuvio.app.features.caliumsocial

import com.nuvio.app.core.calium.CaliumDataClient
import com.nuvio.app.core.calium.CaliumDataMethod
import com.nuvio.app.core.calium.CaliumDataRequest

/**
 * Query-capable adapter over the shared Calium data client.
 *
 * The existing [CaliumRoomGateway] seam takes a bare path and the transport adapter does
 * not parse a query string, while `PATCH /api/rooms?mode=public` requires one. This adapter
 * reuses the same [CaliumDataClient] as the gateway, so auth, cookie, Origin/Referer,
 * credential-query refusal, body limits and 401 handling are unchanged; it is not a second
 * HTTP client.
 */
internal class CaliumDataRoomQuery(
    private val data: CaliumDataClient,
) : CaliumRoomQuery {
    override suspend fun request(
        method: CaliumRoomHttpMethod,
        path: String,
        query: Map<String, String>,
        body: String?,
    ): CaliumRoomHttpResponse {
        val response = data.execute(
            CaliumDataRequest(
                method = method.toDataMethod(),
                path = path,
                query = query,
                body = body,
            ),
        )
        return CaliumRoomHttpResponse(status = response.status, body = response.body)
    }
}

private fun CaliumRoomHttpMethod.toDataMethod(): CaliumDataMethod = when (this) {
    CaliumRoomHttpMethod.Get -> CaliumDataMethod.Get
    CaliumRoomHttpMethod.Post -> CaliumDataMethod.Post
    CaliumRoomHttpMethod.Patch -> CaliumDataMethod.Patch
    CaliumRoomHttpMethod.Delete -> CaliumDataMethod.Delete
}
