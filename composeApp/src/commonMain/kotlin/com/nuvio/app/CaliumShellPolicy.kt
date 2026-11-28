package com.nuvio.app

/**
 * Calium shell switches shared by the app shell and the features it still renders.
 *
 * Keep this file tiny: it exists so Calium can turn upstream Nuvio shell behaviour off without
 * editing the owning feature. See `docs/calium-shell-handoff.md` for the integration contract.
 */
internal object CaliumShellPolicy {
    /** Upstream Nuvio in-app updater: off in Calium, so no update check runs at startup. */
    const val upstreamUpdateFlowEnabled: Boolean = false

    /**
     * The app gate follows the Calium account session instead of the hosted Nuvio/Supabase
     * auth + profile gate. When this is on, no hosted auth, device registration, membership,
     * profile or avatar startup runs.
     *
     * With no Calium transport installed the gate falls back to a guest shell rather than the
     * hosted account surface; it never renders the Nuvio login screen.
     */
    const val caliumSessionEnabled: Boolean = true

    /**
     * Guest browsing on the Calium shell.
     *
     * `SignedOut`, `Expired` and "no transport installed yet" open the catalog directly instead
     * of the hosted login. The account surface is reached from Settings > Account, so a guest
     * can browse catalog, details and playback and only meets Calium auth when they choose to
     * sign in. Turning this off restores the previous login-gate behaviour.
     */
    const val guestBrowsingEnabled: Boolean = true
}
