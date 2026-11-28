package com.nuvio.app.features.caliumsocial

/**
 * What the UI can safely copy or open for a Calium room invite.
 *
 * The server returns a relative `inviteUrl` (`/oda/{id}?code=...`). A relative path is not
 * an openable link outside the Calium origin, so without a configured origin the UI copies
 * the code and shows it instead of pretending the path is a URL.
 */
internal sealed interface CaliumInviteTarget {
    data class Url(val value: String) : CaliumInviteTarget

    data class Code(val value: String) : CaliumInviteTarget
}

internal fun caliumInviteTarget(
    origin: String?,
    inviteUrl: String?,
    code: String,
): CaliumInviteTarget {
    val link = inviteUrl?.trim().orEmpty()
    if (link.startsWith("https://") || link.startsWith("http://")) {
        return CaliumInviteTarget.Url(link)
    }
    val base = origin?.trim().orEmpty().trimEnd('/')
    val usableBase = base.startsWith("https://") || base.startsWith("http://")
    if (usableBase && link.startsWith("/") && !link.startsWith("//")) {
        return CaliumInviteTarget.Url("$base$link")
    }
    return CaliumInviteTarget.Code(code.trim())
}
