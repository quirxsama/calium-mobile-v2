package com.nuvio.app.core.calium

/**
 * Validated origin-relative path for Calium content GETs.
 *
 * Content paths must never be absolute URLs: the target origin is chosen by
 * [CaliumEnvironment.contentOrigin], never by a caller or a response body. This keeps the
 * debug fixture on `:8123` and the release build on the configured API origin.
 */
internal class CaliumContentPath private constructor(val value: String) {
    companion object {
        fun parse(path: String): CaliumContentPath {
            require(path.startsWith("/") && !path.startsWith("//")) {
                "Calium content path must be origin-relative"
            }
            require(!path.contains('?') && !path.contains('#')) {
                "Calium content path must not contain a query or fragment"
            }
            CaliumUrlSafety.requireNoCredentialQuery(path)
            return CaliumContentPath(path)
        }
    }
}
