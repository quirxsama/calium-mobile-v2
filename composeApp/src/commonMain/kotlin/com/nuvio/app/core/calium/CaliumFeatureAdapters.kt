package com.nuvio.app.core.calium

import com.nuvio.app.features.caliumaccount.CaliumHttpMethod
import com.nuvio.app.features.caliumaccount.CaliumRequest
import com.nuvio.app.features.caliumaccount.CaliumRequestExecutor
import com.nuvio.app.features.caliumaccount.CaliumResponse
import com.nuvio.app.features.caliumcontent.CaliumContentTransport
import com.nuvio.app.features.caliumcontent.CaliumTransportResponse

/**
 * Adapters from the shared [CaliumDataClient] to the lane-owned request seams.
 *
 * The content/account/social lanes keep their own interfaces and wire models; this file only
 * bridges them to one transport so origin, cookie, retry and redaction rules live in one place.
 */
fun CaliumDataClient.asContentTransport(): CaliumContentTransport =
    CaliumContentTransport { path, parameters ->
        val response = getContent(CaliumContentPath.parse(path), parameters)
        CaliumTransportResponse(status = response.status, body = response.body)
    }

internal fun CaliumDataClient.asAccountRequestExecutor(): CaliumRequestExecutor =
    CaliumRequestExecutor { request ->
        val response = execute(request.toDataRequest())
        CaliumResponse(status = response.status, body = response.body)
    }

private fun CaliumRequest.toDataRequest(): CaliumDataRequest = CaliumDataRequest(
    method = when (method) {
        CaliumHttpMethod.Get -> CaliumDataMethod.Get
        CaliumHttpMethod.Post -> CaliumDataMethod.Post
        CaliumHttpMethod.Delete -> CaliumDataMethod.Delete
    },
    path = path,
    body = body,
    bearerToken = bearerToken,
    headers = headers,
)
