package com.nuvio.app.features.caliumaccount

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Calium `/api/auth/…` calls. The token is only kept in [CaliumAccountSession] and the
 * platform secure store; it is never serialized into cached account data or logs.
 */
internal class CaliumAuthApi(
    private val executor: CaliumRequestExecutor,
    private val patchExecutor: CaliumPatchExecutor = CaliumRuntimePatchExecutor,
) {
    suspend fun login(email: String, password: String): CaliumAccountSession {
        val body = buildJsonObject {
            put("email", email.trim())
            put("password", password)
        }.toString()
        return sessionFrom(
            executor.executeSafely(
                CaliumRequest(method = CaliumHttpMethod.Post, path = CaliumPaths.LOGIN, body = body),
            ),
        )
    }

    suspend fun register(email: String, username: String, password: String): CaliumAccountSession {
        val body = buildJsonObject {
            put("email", email.trim())
            put("username", username.trim())
            put("password", password)
        }.toString()
        return sessionFrom(
            executor.executeSafely(
                CaliumRequest(method = CaliumHttpMethod.Post, path = CaliumPaths.REGISTER, body = body),
            ),
        )
    }

    /** Returns the current user or throws [CaliumAccountException.Unauthorized] when anonymous. */
    suspend fun me(token: String): CaliumAccountUser {
        val response = executor.executeSafely(
            CaliumRequest(
                method = CaliumHttpMethod.Get,
                path = CaliumPaths.ME,
                bearerToken = token,
            ),
        )
        ensureAuthorized(response)
        val envelope = decodeEnvelope<CaliumAuthEnvelope>(response)
        val user = envelope.user
        if (!envelope.success || user == null || user.id.isBlank()) {
            throw CaliumAccountException.Unauthorized(envelope.error)
        }
        return user.toAccountUser()
    }

    /** Best-effort remote sign-out; an already-invalid token is treated as success. */
    suspend fun logout(token: String) {
        val response = executor.executeSafely(
            CaliumRequest(
                method = CaliumHttpMethod.Post,
                path = CaliumPaths.LOGOUT,
                bearerToken = token,
            ),
        )
        if (response.status == 401) return
        if (response.status !in 200..299) {
            throw CaliumAccountException.Http(
                response.status,
                errorMessage(response) ?: "Calium isteği başarısız.",
            )
        }
    }

    /** `POST /api/account/delete {password}`; the server deletes the account and clears the cookie. */
    suspend fun deleteAccount(token: String, password: String) {
        val body = buildJsonObject {
            put("password", password)
        }.toString()
        val response = executor.executeSafely(
            CaliumRequest(
                method = CaliumHttpMethod.Post,
                path = CaliumPaths.ACCOUNT_DELETE,
                body = body,
                bearerToken = token,
            ),
        )
        ensureAuthorized(response)
        val envelope = decodeEnvelope<CaliumAuthEnvelope>(response)
        if (!envelope.success) {
            throw CaliumAccountException.Http(
                response.status,
                envelope.error?.takeIf { it.isNotBlank() } ?: "Calium hesabı silinemedi.",
            )
        }
    }

    /**
     * `PATCH /api/account` with the editable profile fields. Null display name/bio clear the
     * value on the server; the response carries the updated user.
     */
    suspend fun updateProfile(
        token: String,
        update: CaliumProfileUpdate,
    ): CaliumAccountUser {
        val body = buildJsonObject {
            put("displayName", update.displayName?.let(::JsonPrimitive) ?: JsonNull)
            put("bio", update.bio?.let(::JsonPrimitive) ?: JsonNull)
            put("profilePublic", update.profilePublic)
            put("listsPublic", update.listsPublic)
            put("historyPublic", update.historyPublic)
            put("commentsPublic", update.commentsPublic)
            put("isPrivate", update.isPrivate)
            when (val avatar = update.avatar) {
                null -> Unit
                CaliumAvatarUpdate.Clear -> put("avatarUrl", JsonNull)
                is CaliumAvatarUpdate.Value -> put("avatarUrl", JsonPrimitive(avatar.url))
            }
        }.toString()
        val response = patchExecutor.patch(
            path = CaliumPaths.ACCOUNT,
            body = body,
            bearerToken = token,
        )
        ensureAuthorized(response)
        val envelope = decodeEnvelope<CaliumAuthEnvelope>(response)
        val user = envelope.user
        if (!envelope.success || user == null) {
            throw CaliumAccountException.Http(
                response.status,
                envelope.error?.takeIf { it.isNotBlank() } ?: "Calium profili güncellenemedi.",
            )
        }
        return user.toAccountUser()
    }

    /** `PATCH /api/account/password {currentPassword,newPassword}`. */
    suspend fun changePassword(
        token: String,
        currentPassword: String,
        newPassword: String,
    ) {
        val body = buildJsonObject {
            put("currentPassword", currentPassword)
            put("newPassword", newPassword)
        }.toString()
        val response = patchExecutor.patch(
            path = CaliumPaths.ACCOUNT_PASSWORD,
            body = body,
            bearerToken = token,
        )
        ensureAuthorized(response)
        val envelope = decodeEnvelope<CaliumAuthEnvelope>(response)
        if (!envelope.success) {
            throw CaliumAccountException.Http(
                response.status,
                envelope.error?.takeIf { it.isNotBlank() } ?: "Calium şifresi değiştirilemedi.",
            )
        }
    }

    private fun sessionFrom(response: CaliumResponse): CaliumAccountSession {
        ensureAuthorized(response)
        val envelope = decodeEnvelope<CaliumAuthResponse>(response)
        val token = envelope.token
        val user = envelope.user
        if (!envelope.success || token.isNullOrBlank() || user == null || user.id.isBlank()) {
            throw CaliumAccountException.Http(
                response.status,
                envelope.error?.takeIf { it.isNotBlank() } ?: "Calium oturumu açılamadı.",
            )
        }
        return CaliumAccountSession(token = token, user = user.toAccountUser())
    }

    private fun ensureAuthorized(response: CaliumResponse) {
        if (response.status == 401) {
            throw CaliumAccountException.Unauthorized(errorMessage(response))
        }
        if (response.status !in 200..299) {
            throw CaliumAccountException.Http(
                response.status,
                errorMessage(response) ?: "Calium isteği başarısız.",
            )
        }
    }

    private fun errorMessage(response: CaliumResponse): String? =
        runCatching { decodeEnvelope<CaliumAuthEnvelope>(response).error }.getOrNull()
            ?.takeIf { it.isNotBlank() }

    private inline fun <reified T> decodeEnvelope(response: CaliumResponse): T = try {
        caliumSyncJson.decodeFromString<T>(response.body)
    } catch (error: Throwable) {
        if (error is CaliumAccountException) throw error
        throw CaliumAccountException.InvalidResponse(
            error.message?.takeIf { it.isNotBlank() } ?: "Calium yanıtı okunamadı.",
        )
    }
}
