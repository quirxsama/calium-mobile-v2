package com.nuvio.app.core.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkConditionResolutionHostTest {

    @Test
    fun `no configured server endpoint stays online and never probes`() = runBlocking {
        var probes = 0
        val condition = resolveServerCondition(
            internetReachable = true,
            serverUrls = emptyList(),
            probeServer = {
                probes += 1
                false
            },
        )

        assertEquals(NetworkCondition.Online, condition)
        assertEquals(0, probes)
    }

    @Test
    fun `missing internet is reported before any server probe`() = runBlocking {
        var probes = 0
        val condition = resolveServerCondition(
            internetReachable = false,
            serverUrls = listOf("https://server.invalid/rest/v1/"),
            probeServer = {
                probes += 1
                true
            },
        )

        assertEquals(NetworkCondition.NoInternet, condition)
        assertEquals(0, probes)
    }

    @Test
    fun `every configured endpoint failing reports servers unreachable`() = runBlocking {
        var probes = 0
        val condition = resolveServerCondition(
            internetReachable = true,
            serverUrls = listOf("https://primary.invalid/rest/v1/", "https://fallback.invalid/rest/v1/"),
            probeServer = {
                probes += 1
                false
            },
        )

        assertEquals(NetworkCondition.ServersUnreachable, condition)
        assertEquals(2, probes)
    }

    @Test
    fun `first reachable endpoint keeps the app online and stops probing`() = runBlocking {
        var probes = 0
        val condition = resolveServerCondition(
            internetReachable = true,
            serverUrls = listOf("https://primary.invalid/rest/v1/", "https://fallback.invalid/rest/v1/"),
            probeServer = {
                probes += 1
                true
            },
        )

        assertEquals(NetworkCondition.Online, condition)
        assertEquals(1, probes)
    }
}
