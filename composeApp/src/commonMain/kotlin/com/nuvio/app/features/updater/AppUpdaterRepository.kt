package com.nuvio.app.features.updater

import com.nuvio.app.CaliumShellPolicy
import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.updates_github_api_error
import org.jetbrains.compose.resources.getString

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String? = null,
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String? = null,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
internal data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long? = null,
    val state: String? = null,
    @SerialName("content_type") val contentType: String? = null,
)

internal class NoChannelReleaseException : IllegalStateException()

internal object AppUpdaterRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun getLatestChannelUpdate(channel: UpdateChannel): Result<AppUpdate> = runCatching {
        check(CaliumShellPolicy.caliumUpdateFlowEnabled)
        val response = httpRequestRaw(
            method = "GET",
            url = "https://api.github.com/repos/quirxsama/calium-mobile-v2/releases?per_page=30",
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "CaliumMobile",
            ),
            body = "",
        )
        currentCoroutineContext().ensureActive()
        if (response.status == 404) throw NoChannelReleaseException()
        if (response.status !in 200..299) {
            error(getString(Res.string.updates_github_api_error, response.status))
        }
        selectCaliumUpdate(response.body, channel)
            ?: throw NoChannelReleaseException()
    }

    private val caliumTag = Regex("""v(\d+\.\d+\.\d+)-(\d+)""")
    private val caliumTitle = Regex("""Calium (\d+\.\d+\.\d+) \((\d+)\) · build (\d+)""")
    private const val universalApk = "androidApp-full-universal-release.apk"

    internal fun selectCaliumUpdate(body: String, channel: UpdateChannel): AppUpdate? =
        json.decodeFromString<List<GitHubReleaseDto>>(body).asSequence()
            .filter { !it.draft && (channel == UpdateChannel.BETA || !it.prerelease) }
            .mapNotNull { release ->
                val tag = release.tagName ?: return@mapNotNull null
                val tagMatch = caliumTag.matchEntire(tag) ?: return@mapNotNull null
                val title = release.name ?: return@mapNotNull null
                val titleMatch = caliumTitle.matchEntire(title) ?: return@mapNotNull null
                if (tagMatch.groupValues[1] != titleMatch.groupValues[1] ||
                    tagMatch.groupValues[2] != titleMatch.groupValues[3]) return@mapNotNull null
                val versionCode = titleMatch.groupValues[2].toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                val build = tagMatch.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                val repoUrl = "https://github.com/quirxsama/calium-mobile-v2/releases"
                val assetUrl = "$repoUrl/download/$tag/$universalApk"
                val asset = release.assets.firstOrNull {
                    it.name == universalApk && it.browserDownloadUrl == assetUrl &&
                        it.state == "uploaded" && (it.size ?: 0L) > 0L
                } ?: return@mapNotNull null
                build to AppUpdate(
                    tag = tag,
                    title = title,
                    notes = release.body.orEmpty(),
                    releaseUrl = "$repoUrl/tag/$tag",
                    assetName = asset.name,
                    assetUrl = assetUrl,
                    assetSizeBytes = asset.size,
                    versionCode = versionCode,
                )
            }
            .maxWithOrNull(compareBy<Pair<Long, AppUpdate>> { it.second.versionCode }.thenBy { it.first })
            ?.second

    internal fun releasePath(channel: UpdateChannel): String = when (channel) {
        UpdateChannel.STABLE -> "releases/latest"
        UpdateChannel.BETA -> "releases?per_page=100"
    }

    internal fun selectUpdate(
        responseBody: String,
        channel: UpdateChannel,
        supportedAbis: List<String>,
    ): AppUpdate? {
        val releases = when (channel) {
            UpdateChannel.STABLE -> listOf(json.decodeFromString<GitHubReleaseDto>(responseBody))
            UpdateChannel.BETA -> json.decodeFromString<List<GitHubReleaseDto>>(responseBody)
        }
        return ReleaseSelector.eligibleReleases(releases, channel).firstNotNullOfOrNull { release ->
            val asset = chooseBestApkAsset(release.assets, supportedAbis) ?: return@firstNotNullOfOrNull null
            val tag = release.tagName?.takeIf { VersionUtils.parse(it) != null }
                ?: release.name.orEmpty()
            AppUpdate(
                tag = tag,
                title = release.name?.takeIf { it.isNotBlank() } ?: tag,
                notes = release.body.orEmpty(),
                releaseUrl = release.htmlUrl,
                assetName = asset.name,
                assetUrl = asset.browserDownloadUrl,
                assetSizeBytes = asset.size,
            )
        }
    }

    private fun chooseBestApkAsset(
        assets: List<GitHubAssetDto>,
        supportedAbis: List<String>,
    ): GitHubAssetDto? {
        val apkAssets = assets.filter { asset ->
            asset.name.endsWith(".apk", ignoreCase = true) ||
                asset.contentType == "application/vnd.android.package-archive"
        }
        for (abi in supportedAbis) {
            apkAssets.firstOrNull { it.name.contains(abi, ignoreCase = true) }?.let { return it }
        }
        return apkAssets.firstOrNull { asset ->
            val name = asset.name.lowercase()
            name.contains("universal") || name.contains("all")
        } ?: apkAssets.firstOrNull()
    }
}
