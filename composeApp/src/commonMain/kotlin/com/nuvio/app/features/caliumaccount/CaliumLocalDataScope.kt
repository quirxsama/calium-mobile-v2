package com.nuvio.app.features.caliumaccount

import kotlinx.atomicfu.atomic

/**
 * Local storage identity for Calium accounts.
 *
 * Library/watch-progress/watched payloads are keyed by Nuvio profile id. On the Calium path the
 * profile id alone is not unique across accounts, so the active account id is added as a storage
 * namespace:
 * - signed in or expired with a cached account -> `calium_account_<id>_...`
 * - guest / signed out / runtime not installed -> the legacy key (one guest namespace)
 *
 * Scopes are stable: signing out does not delete the account payload, and re-authenticating the
 * same account restores it. Account deletion clears the captured prefix explicitly.
 */
internal object CaliumLocalDataScope {
    private val accountId = atomic<String?>(null)

    fun currentAccountId(): String? = accountId.value

    fun prefix(): String? = accountId.value?.let(::prefixFor)

    fun prefixFor(id: String): String = "calium_account_${id.filter { it.isLetterOrDigit() }}_"

    fun scopedKey(baseKey: String, prefix: String? = prefix()): String =
        if (prefix == null) baseKey else prefix + baseKey

    /** Returns true when the storage identity changed and local repositories must reload. */
    fun updateFrom(state: CaliumAccountState): Boolean {
        val target = when (state.status) {
            CaliumSessionStatus.SignedIn,
            CaliumSessionStatus.Expired,
            -> state.user?.id
            CaliumSessionStatus.Loading,
            CaliumSessionStatus.SignedOut,
            -> null
        }
        return accountId.getAndSet(target) != target
    }

    /** Resets to the guest namespace; used when the Calium runtime is uninstalled. */
    fun reset(): Boolean = accountId.getAndSet(null) != null
}
