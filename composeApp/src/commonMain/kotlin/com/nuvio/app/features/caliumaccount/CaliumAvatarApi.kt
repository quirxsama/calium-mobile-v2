package com.nuvio.app.features.caliumaccount

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Public Calium avatar gallery (`GET /api/avatar-presets`).
 *
 * The route returns up to 32 characters from the top four anime, or the characters of
 * `?animeId=`. Links are origin-relative asset-proxy paths; callers resolve them against the
 * Calium API origin before storing one in `avatarUrl` because `PATCH /api/account` rejects
 * relative values.
 */
@Serializable
internal data class CaliumAvatarPreset(
    @SerialName("ID") val id: String,
    val name: String = "",
    val link: String? = null,
)

@Serializable
internal data class CaliumAvatarPresetEnvelope(
    val success: Boolean,
    val avatars: List<CaliumAvatarPreset> = emptyList(),
    val source: String? = null,
    val error: String? = null,
)

internal data class CaliumAvatarCatalog(
    val presets: List<CaliumAvatarPreset>,
    val source: String?,
)

internal class CaliumAvatarPresetsApi(
    private val executor: CaliumRequestExecutor,
) {
    suspend fun presets(): CaliumAvatarCatalog {
        val response = executor.executeSafely(
            CaliumRequest(method = CaliumHttpMethod.Get, path = CaliumPaths.AVATAR_PRESETS),
        )
        if (response.status == 401) {
            throw CaliumAccountException.Unauthorized(errorMessage(response))
        }
        val envelope = decodeOrThrow(response)
        if (response.status !in 200..299 || !envelope.success) {
            throw CaliumAccountException.Http(
                response.status,
                envelope.error?.takeIf { it.isNotBlank() }
                    ?: errorMessage(response)
                    ?: "Calium avatarları yüklenemedi.",
            )
        }
        return CaliumAvatarCatalog(
            presets = envelope.avatars
                .filter { it.id.isNotBlank() && !it.link.isNullOrBlank() }
                .distinctBy { it.id },
            source = envelope.source?.takeIf { it.isNotBlank() },
        )
    }

    private fun decodeOrThrow(response: CaliumResponse): CaliumAvatarPresetEnvelope = try {
        caliumSyncJson.decodeFromString<CaliumAvatarPresetEnvelope>(response.body)
    } catch (error: Throwable) {
        if (error is CaliumAccountException) throw error
        throw CaliumAccountException.InvalidResponse(
            error.message?.takeIf { it.isNotBlank() } ?: "Calium avatar yanıtı okunamadı.",
        )
    }

    private fun errorMessage(response: CaliumResponse): String? = runCatching {
        caliumSyncJson.parseToJsonElement(response.body)
            .jsonObject["error"]
            ?.jsonPrimitive
            ?.contentOrNull
    }.getOrNull()?.takeIf { it.isNotBlank() }
}

/** Caches one public catalog for the installed runtime; the data is not account-scoped. */
internal class CaliumAvatarRepository(
    private val api: CaliumAvatarPresetsApi,
) {
    private var cached: CaliumAvatarCatalog? = null

    suspend fun presets(force: Boolean = false): Result<CaliumAvatarCatalog> {
        val current = cached
        if (current != null && !force) return Result.success(current)
        return try {
            val loaded = api.presets()
            cached = loaded
            Result.success(loaded)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    fun clear() {
        cached = null
    }
}
