package com.nuvio.app.features.caliumaccount

/**
 * PATCH seam for the account settings endpoints.
 *
 * The lane request enum only carries GET/POST/DELETE because that is all sync/auth need.
 * Profile and password updates use PATCH on the Calium server; Gate 0's shared
 * [com.nuvio.app.core.calium.CaliumDataClient] already supports PATCH, so the default
 * implementation in `CaliumRuntimePatchExecutor` goes through that installed client instead of
 * adding a second HTTP stack or editing the shared bridge.
 */
internal fun interface CaliumPatchExecutor {
    suspend fun patch(path: String, body: String, bearerToken: String): CaliumResponse
}
