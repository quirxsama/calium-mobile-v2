package com.nuvio.app.core.calium

import io.ktor.client.HttpClient

/** Platform Ktor engine with the WebSockets plugin, used only by Calium `/ws`. */
internal expect fun createCaliumRealtimeHttpClient(): HttpClient
