package com.nuvio.app.features.caliumaccount

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Calium `/api/lists` contracts (verified against the original server routes).
 *
 * - `GET /api/lists` returns the caller's lists only; the server ignores `?mode` (the Flutter
 *   client asks for `mode=my`, the web page calls the bare path).
 * - `POST /api/lists {name, description?, isPublic?}` -> 201 `{success, list}`.
 * - `GET /api/lists/{id}` -> `{success, list, isOwner, liked}`; non-owners get 403 for private.
 * - `POST/DELETE /api/lists/{id}/items` add/remove one `{animeId, name, poster?}`.
 * - `DELETE /api/lists/{id}` deletes the list (owner only).
 * Public-list browsing lives on the profile route (`/api/users/{username}`), not here, and
 * likes only make sense for other users' public lists, so this lane exposes my lists only.
 */

@Serializable
internal data class CaliumListCounts(
    val items: Int = 0,
    val likes: Int = 0,
)

@Serializable
internal data class CaliumListItemWire(
    val id: String = "",
    val listId: String = "",
    val animeId: String,
    val name: String,
    val poster: String? = null,
    val addedAt: String? = null,
)

@Serializable
internal data class CaliumListUserWire(
    val username: String = "",
    val displayName: String? = null,
    val avatarUrl: String? = null,
)

@Serializable
internal data class CaliumUserListWire(
    val id: String,
    val userId: String = "",
    val name: String,
    val description: String? = null,
    val isPublic: Boolean = true,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    @SerialName("_count") val counts: CaliumListCounts? = null,
    val items: List<CaliumListItemWire> = emptyList(),
    val user: CaliumListUserWire? = null,
)

@Serializable
internal data class CaliumListsEnvelope(
    val success: Boolean,
    val lists: List<CaliumUserListWire> = emptyList(),
    val list: CaliumUserListWire? = null,
    val item: CaliumListItemWire? = null,
    val isOwner: Boolean? = null,
    val liked: Boolean? = null,
    val error: String? = null,
)

internal data class CaliumListSummary(
    val id: String,
    val name: String,
    val description: String?,
    val isPublic: Boolean,
    val itemCount: Int,
    val likeCount: Int,
    /** Present for liked lists (`/api/lists/liked`); null for the caller's own lists. */
    val ownerUsername: String? = null,
    val ownerDisplayName: String? = null,
    val ownerAvatarUrl: String? = null,
) {
    val ownerName: String?
        get() = ownerDisplayName?.takeIf { it.isNotBlank() }
            ?: ownerUsername?.takeIf { it.isNotBlank() }
}

internal data class CaliumListEntry(
    val animeId: String,
    val name: String,
    val poster: String?,
    val addedAt: String?,
)

internal data class CaliumListDetail(
    val summary: CaliumListSummary,
    val entries: List<CaliumListEntry>,
    val isOwner: Boolean,
    val liked: Boolean,
)

internal fun CaliumUserListWire.toSummary(): CaliumListSummary = CaliumListSummary(
    id = id,
    name = name,
    description = description,
    isPublic = isPublic,
    // The detail route only includes `_count.likes`; the list route includes item counts.
    itemCount = if (items.isNotEmpty()) items.size else counts?.items ?: 0,
    likeCount = counts?.likes ?: 0,
    ownerUsername = user?.username?.takeIf { it.isNotBlank() },
    ownerDisplayName = user?.displayName?.takeIf { it.isNotBlank() },
    ownerAvatarUrl = user?.avatarUrl?.takeIf { it.isNotBlank() },
)

internal fun CaliumListItemWire.toEntry(): CaliumListEntry = CaliumListEntry(
    animeId = animeId,
    name = name,
    poster = poster,
    addedAt = addedAt,
)

internal fun CaliumListsEnvelope.toDetail(): CaliumListDetail {
    val wire = list ?: throw CaliumAccountException.InvalidResponse("Calium listesi okunamadı.")
    return CaliumListDetail(
        summary = wire.toSummary(),
        entries = wire.items.map(CaliumListItemWire::toEntry),
        isOwner = isOwner ?: false,
        liked = liked ?: false,
    )
}
