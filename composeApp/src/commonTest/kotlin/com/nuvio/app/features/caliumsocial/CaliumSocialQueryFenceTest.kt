package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumSocialQueryFenceTest {

    @Test
    fun latestQueryWinsAndStaleResponseCannotOverwriteIt() = runBlocking {
        val query = DeferredQuery()
        val repository = CaliumSocialRepository(
            CaliumSocialApi(CaliumHttp(UnusedGateway()), query),
        )

        val first = launch { repository.search("bob") }
        query.awaitRequest("bob")
        val second = launch { repository.search("cara") }
        query.awaitRequest("cara")

        query.complete("cara", users("cara"))
        second.join()
        assertEquals("cara", repository.state.value.completedSearchQuery)
        assertEquals("cara", repository.state.value.searchResults.single().username)

        query.complete("bob", users("bob"))
        first.join()
        assertEquals("cara", repository.state.value.completedSearchQuery)
        assertEquals("cara", repository.state.value.searchResults.single().username)
        assertFalse(repository.state.value.searching)
    }

    @Test
    fun emptyIsOnlyMarkedCompletedAfterASuccessfulCurrentQuery() = runBlocking {
        val query = DeferredQuery()
        val repository = CaliumSocialRepository(
            CaliumSocialApi(CaliumHttp(UnusedGateway()), query),
        )

        val search = launch { repository.search("nobody") }
        query.awaitRequest("nobody")
        assertTrue(repository.state.value.searching)
        assertNull(repository.state.value.completedSearchQuery)

        query.complete("nobody", """{"success":true,"items":[]}""")
        search.join()
        assertFalse(repository.state.value.searching)
        assertEquals("nobody", repository.state.value.completedSearchQuery)
        assertTrue(repository.state.value.searchResults.isEmpty())
        assertNull(repository.state.value.error)
    }

    @Test
    fun failureDoesNotCompleteTheQuery() = runBlocking {
        val query = DeferredQuery()
        val repository = CaliumSocialRepository(
            CaliumSocialApi(CaliumHttp(UnusedGateway()), query),
        )

        val search = launch { repository.search("bob") }
        query.awaitRequest("bob")
        query.complete("bob", """{"success":false,"error":"boom"}""", status = 500)
        search.join()

        assertFalse(repository.state.value.searching)
        assertNull(repository.state.value.completedSearchQuery)
        assertTrue(repository.state.value.searchResults.isEmpty())
        assertEquals(CaliumRoomError.Unknown, repository.state.value.error)
    }

    private fun users(name: String): String =
        """{"success":true,"items":[{"id":"$name","username":"$name","followStatus":"following"}]}"""

    private class DeferredQuery : CaliumRoomQuery {
        private val gates = mutableMapOf<String, CompletableDeferred<CaliumRoomHttpResponse>>()

        override suspend fun request(
            method: CaliumRoomHttpMethod,
            path: String,
            query: Map<String, String>,
            body: String?,
        ): CaliumRoomHttpResponse {
            assertEquals(CaliumRoomHttpMethod.Get, method)
            assertEquals(CaliumSocialPaths.USER_SEARCH, path)
            val term = query.getValue("q")
            val gate = CompletableDeferred<CaliumRoomHttpResponse>()
            gates[term] = gate
            return gate.await()
        }

        suspend fun awaitRequest(term: String) {
            while (term !in gates) yield()
        }

        fun complete(term: String, body: String, status: Int = 200) {
            gates.getValue(term).complete(CaliumRoomHttpResponse(status, body))
        }
    }

    private class UnusedGateway : CaliumRoomGateway {
        override suspend fun request(
            method: CaliumRoomHttpMethod,
            path: String,
            body: String?,
        ): CaliumRoomHttpResponse = error("search must use the query seam")

        override suspend fun connect(): CaliumRoomSocket = error("not used")
    }
}
