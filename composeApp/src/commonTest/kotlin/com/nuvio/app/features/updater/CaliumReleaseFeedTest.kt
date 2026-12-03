package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CaliumReleaseFeedTest {
    @Test
    fun usesVersionCodeThenBuildAndSelectsOnlyTheUniversalApp() {
        val body = "[${release(210, 6)},${release(209, 9)},${release(210, 7)},${release(211, 8, draft = true)}]"
        val update = AppUpdaterRepository.selectCaliumUpdate(body, UpdateChannel.STABLE)
        assertEquals(210L, update?.versionCode)
        assertEquals("v2.1.0-7", update?.tag)
        assertEquals("androidApp-full-universal-release.apk", update?.assetName)
    }

    @Test
    fun rejectsAnAssetOutsideTheCaliumRepository() {
        assertNull(AppUpdaterRepository.selectCaliumUpdate(
            "[${release(210, 5).replace("quirxsama/calium-mobile-v2", "someone/other")}]", UpdateChannel.STABLE,
        ))
    }

    private fun release(code: Int, build: Int, draft: Boolean = false) = """
        {
          "tag_name": "v2.1.0-$build",
          "name": "Calium 2.1.0 ($code) · build $build",
          "draft": $draft,
          "assets": [
            {
              "name": "androidApp-full-universal-release.apk",
              "state": "uploaded",
              "size": 153,
              "browser_download_url": "https://github.com/quirxsama/calium-mobile-v2/releases/download/v2.1.0-$build/androidApp-full-universal-release.apk"
            }
          ]
        }
    """.trimIndent()
}
