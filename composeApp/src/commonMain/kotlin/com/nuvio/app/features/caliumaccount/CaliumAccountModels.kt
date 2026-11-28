package com.nuvio.app.features.caliumaccount

import kotlinx.serialization.Serializable

/**
 * Calium account wire and domain models.
 *
 * Field names follow the original server (the auth route handlers return
 * `{success, token?, user?, error?}` and `/api/auth/me` returns `200` with
 * `{"success":false,"user":null}` for an anonymous caller). Only the fields the app needs are
 * modelled; the JSON reader ignores the rest.
 */

@Serializable
internal data class CaliumUserWire(
    val id: String,
    val email: String? = null,
    val username: String = "",
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val role: String? = null,
    val bio: String? = null,
    val profilePublic: Boolean = true,
    val listsPublic: Boolean = true,
    val historyPublic: Boolean = true,
    val commentsPublic: Boolean = true,
    val isPrivate: Boolean = false,
)

@Serializable
internal data class CaliumAuthResponse(
    val success: Boolean,
    val token: String? = null,
    val user: CaliumUserWire? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumAuthEnvelope(
    val success: Boolean,
    val user: CaliumUserWire? = null,
    val error: String? = null,
)

/** Account identity safe to cache and show while offline. Never contains the token. */
@Serializable
internal data class CaliumAccountUser(
    val id: String,
    val username: String,
    val email: String? = null,
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val role: String? = null,
    val bio: String? = null,
    val profilePublic: Boolean = true,
    val listsPublic: Boolean = true,
    val historyPublic: Boolean = true,
    val commentsPublic: Boolean = true,
    val isPrivate: Boolean = false,
)

/** Editable fields of `PATCH /api/account`; the server accepts null display name/bio to clear. */
internal data class CaliumProfileUpdate(
    val displayName: String?,
    val bio: String?,
    val profilePublic: Boolean,
    val listsPublic: Boolean,
    val historyPublic: Boolean,
    val commentsPublic: Boolean,
    val isPrivate: Boolean,
    /** `null` leaves the avatar untouched; [CaliumAvatarUpdate] sets or clears it. */
    val avatar: CaliumAvatarUpdate? = null,
)

/** Avatar part of `PATCH /api/account {avatarUrl}`; omitted entirely when unchanged. */
internal sealed interface CaliumAvatarUpdate {
    data object Clear : CaliumAvatarUpdate
    data class Value(val url: String) : CaliumAvatarUpdate
}

internal fun CaliumUserWire.toAccountUser(): CaliumAccountUser = CaliumAccountUser(
    id = id,
    username = username,
    email = email,
    displayName = displayName,
    avatarUrl = avatarUrl,
    role = role,
    bio = bio,
    profilePublic = profilePublic,
    listsPublic = listsPublic,
    historyPublic = historyPublic,
    commentsPublic = commentsPublic,
    isPrivate = isPrivate,
)

internal data class CaliumAccountSession(
    val token: String,
    val user: CaliumAccountUser,
)

internal enum class CaliumSessionStatus {
    Loading,
    SignedOut,
    SignedIn,
    /** Token rejected (401); cached account context and local library are kept. */
    Expired,
}

internal data class CaliumAccountState(
    val status: CaliumSessionStatus = CaliumSessionStatus.Loading,
    val user: CaliumAccountUser? = null,
    /** True when the cached account is usable but the last remote call failed offline. */
    val offline: Boolean = false,
    val message: String? = null,
)

internal sealed class CaliumAccountException(message: String) : Exception(message) {
    class Unauthorized(message: String? = null) :
        CaliumAccountException(message ?: "Calium session rejected")

    class Http(val status: Int, message: String) : CaliumAccountException(message)

    class Network(message: String) : CaliumAccountException(message)

    class InvalidResponse(message: String) : CaliumAccountException(message)

    /** A pending OAuth attempt was overtaken by a password login, sign-out or other accept. */
    class StaleAuth(message: String? = null) :
        CaliumAccountException(message ?: "Calium authentication changed")
}

internal fun Throwable.caliumAccountMessage(fallback: String): String = when (this) {
    is CaliumAccountException.Http -> message?.takeIf { it.isNotBlank() } ?: fallback
    is CaliumAccountException.Unauthorized -> message?.takeIf { it.isNotBlank() } ?: fallback
    is CaliumAccountException.InvalidResponse -> fallback
    is CaliumAccountException.Network -> message?.takeIf { it.isNotBlank() } ?: fallback
    is CaliumAccountException.StaleAuth -> message?.takeIf { it.isNotBlank() } ?: fallback
    else -> fallback
}
