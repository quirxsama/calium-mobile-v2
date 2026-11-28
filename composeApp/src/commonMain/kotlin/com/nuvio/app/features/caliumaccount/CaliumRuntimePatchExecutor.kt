package com.nuvio.app.features.caliumaccount

import com.nuvio.app.core.calium.CaliumDataMethod
import com.nuvio.app.core.calium.CaliumDataRequest
import com.nuvio.app.core.calium.CaliumRuntimeHolder

/**
 * Routes account PATCH calls through the installed Gate 0 data client.
 *
 * This is the only account operation that needs PATCH, and the shared client already applies
 * the Calium origin, bearer/cookie headers, retry rules and redaction. No second client and no
 * endpoint constant live here.
 */
internal object CaliumRuntimePatchExecutor : CaliumPatchExecutor {
    override suspend fun patch(
        path: String,
        body: String,
        bearerToken: String,
    ): CaliumResponse {
        val client = CaliumRuntimeHolder.current?.data
            ?: throw CaliumAccountException.Network("Calium transport is not installed.")
        val response = client.execute(
            CaliumDataRequest(
                method = CaliumDataMethod.Patch,
                path = path,
                body = body,
                bearerToken = bearerToken,
            ),
        )
        return CaliumResponse(status = response.status, body = response.body)
    }
}
