package com.nuvio.app.features.party

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.caliumsocial.CaliumHttp
import com.nuvio.app.features.caliumsocial.CaliumRoomGateway
import com.nuvio.app.features.caliumsocial.CaliumRoomHttpMethod
import com.nuvio.app.features.caliumsocial.CaliumRoomHttpResponse
import com.nuvio.app.features.caliumsocial.CaliumRoomQuery
import com.nuvio.app.features.caliumsocial.CaliumRoomSocket
import com.nuvio.app.features.caliumsocial.CaliumSocialApi
import com.nuvio.app.features.caliumsocial.CaliumSocialPaths
import com.nuvio.app.features.caliumsocial.CaliumSocialRepository
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test

/**
 * D6 regression: the combined refresh (`loading`) and a not-yet-loaded empty inbox must never
 * render the empty labels together with the page loader.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class CaliumSocialScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun refreshShowsOnlyThePageLoaderUntilTheListsSettle() {
        val gateway = GatedSocialGateway()
        val repository = CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway)))

        compose.setContent {
            NuvioTheme {
                // The spinner runs an infinite frame loop; freezing it keeps the rule idling.
                CompositionLocalProvider(LocalScreenActive provides false) {
                    CaliumSocialScreen(
                        repository = repository,
                        onBack = {},
                        onOpenRooms = {},
                        onJoinRoom = {},
                    )
                }
            }
        }

        compose.waitUntil(5_000) { repository.state.value.loading }
        compose.onNodeWithText("Loading…").assertIsDisplayed()
        compose.onNodeWithText("No notifications.").assertDoesNotExist()
        compose.onNodeWithText("No friends yet.").assertDoesNotExist()
        compose.onNodeWithText("No pending follow requests.").assertDoesNotExist()

        gateway.release()
        compose.waitUntil(5_000) { !repository.state.value.loading }
        compose.onNodeWithText("Loading…").assertDoesNotExist()
        compose.onNodeWithText("No notifications.").assertIsDisplayed()
        compose.onNodeWithText("No friends yet.").assertIsDisplayed()
        compose.onNodeWithText("No pending follow requests.").assertIsDisplayed()
    }

    /**
     * Answers friends, following and requests with empty envelopes immediately and holds
     * `/api/notifications` until [release], so the screen stays in its combined-refresh state.
     */
    private class GatedSocialGateway : CaliumRoomGateway, CaliumRoomQuery {
        private val notificationsGate = CompletableDeferred<Unit>()

        fun release() {
            notificationsGate.complete(Unit)
        }

        override suspend fun request(
            method: CaliumRoomHttpMethod,
            path: String,
            body: String?,
        ): CaliumRoomHttpResponse = request(method, path, emptyMap(), body)

        override suspend fun request(
            method: CaliumRoomHttpMethod,
            path: String,
            query: Map<String, String>,
            body: String?,
        ): CaliumRoomHttpResponse = when (path) {
            CaliumSocialPaths.FRIENDS, CaliumSocialPaths.FOLLOWING ->
                CaliumRoomHttpResponse(200, """{"success":true,"items":[]}""")

            CaliumSocialPaths.FOLLOW_REQUESTS ->
                CaliumRoomHttpResponse(200, """{"success":true,"requests":[]}""")

            CaliumSocialPaths.NOTIFICATIONS -> {
                notificationsGate.await()
                CaliumRoomHttpResponse(200, """{"success":true,"unreadCount":0,"items":[]}""")
            }

            else -> CaliumRoomHttpResponse(404, """{"success":false,"error":"missing"}""")
        }

        override suspend fun connect(): CaliumRoomSocket = error("social does not open sockets")
    }
}
