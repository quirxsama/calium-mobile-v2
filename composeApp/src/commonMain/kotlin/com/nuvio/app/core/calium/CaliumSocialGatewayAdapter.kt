package com.nuvio.app.core.calium

import com.nuvio.app.features.caliumsocial.CaliumRoomGateway
import com.nuvio.app.features.caliumsocial.CaliumRoomHttpMethod
import com.nuvio.app.features.caliumsocial.CaliumRoomHttpResponse
import com.nuvio.app.features.caliumsocial.CaliumRoomSocket
import kotlinx.coroutines.flow.Flow

/**
 * Adapter from the shared HTTP/WS transport to the social lane's gateway seam.
 *
 * The social lane keeps ownership of the room message codec and room behavior;
 * this adapter only moves raw HTTP bodies and raw text frames.
 */
internal class CaliumSocialGatewayAdapter(
    private val data: CaliumDataClient,
    private val realtime: CaliumRealtimeClient,
) : CaliumRoomGateway {
    override suspend fun request(
        method: CaliumRoomHttpMethod,
        path: String,
        body: String?,
    ): CaliumRoomHttpResponse {
        val response = data.execute(
            CaliumDataRequest(
                method = when (method) {
                    CaliumRoomHttpMethod.Get -> CaliumDataMethod.Get
                    CaliumRoomHttpMethod.Post -> CaliumDataMethod.Post
                    CaliumRoomHttpMethod.Patch -> CaliumDataMethod.Patch
                    CaliumRoomHttpMethod.Delete -> CaliumDataMethod.Delete
                },
                path = path,
                body = body,
            ),
        )
        return CaliumRoomHttpResponse(status = response.status, body = response.body)
    }

    override suspend fun connect(): CaliumRoomSocket =
        RealtimeRoomSocket(realtime.connect())

    private class RealtimeRoomSocket(
        private val connection: CaliumRealtimeConnection,
    ) : CaliumRoomSocket {
        override val frames: Flow<String> get() = connection.frames

        override suspend fun send(raw: String): Boolean = connection.send(raw)

        override suspend fun close() = connection.close()
    }
}
