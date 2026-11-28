package com.nuvio.app

import com.nuvio.app.features.caliumcontent.CaliumContentIds

/**
 * Route-bound validation for Calium social destinations.
 *
 * The social screens hand us ids from API payloads, but routes are restored from saved state
 * and can be constructed by any caller in the module. Validating here keeps a malformed id from
 * becoming a request path or a dead screen.
 */

private const val MaxUsernameLength = 32
private const val MaxListIdLength = 64
private const val MaxAnimeIdLength = 64

/**
 * A routable Calium username. Blank is allowed because the profile surface resolves it through
 * `/api/auth/me`; `me`/`@me` are the same explicit aliases.
 */
internal fun caliumProfileUsername(raw: String?): String? {
    val value = raw?.trim() ?: return null
    if (value.isEmpty() || value == "me" || value == "@me") return value
    if (value.length > MaxUsernameLength) return null
    if (!value.all { it.isLetterOrDigit() || it == '_' }) return null
    return value
}

/** A routable Calium list id (cuid-shaped server id). */
internal fun caliumListId(raw: String?): String? {
    val value = raw?.trim() ?: return null
    if (value.isEmpty() || value.length > MaxListIdLength) return null
    if (!value.all { it.isLetterOrDigit() || it == '_' || it == '-' }) return null
    return value
}

/** Canonical `calium:<animeId>` content id from a raw Anizium id (or an already canonical id). */
internal fun caliumAnimeContentId(raw: String?): String? {
    val value = raw?.trim() ?: return null
    val animeId = CaliumContentIds.animeId(value) ?: value
    if (animeId.isEmpty() || animeId.length > MaxAnimeIdLength) return null
    return CaliumContentIds.contentId(animeId)
}
