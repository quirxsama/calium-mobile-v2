package com.nuvio.app.features.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Host for the Library "Tracking" tab.
 *
 * The tracking lane owns the real tracking list. This wrapper is the only seam the library tab
 * host knows about: when that composable is ready, either pass it through [content] from the
 * Library call site or replace the placeholder body here. The library tab host never imports a
 * tracking UI type, so the two lanes do not have to land in the same phase.
 */
@Composable
internal fun CaliumTrackingLibraryTab(
    modifier: Modifier = Modifier,
    content: (@Composable () -> Unit)? = null,
) {
    val slot = content
    if (slot != null) {
        Box(modifier = modifier.fillMaxSize()) {
            slot()
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        HomeEmptyStateCard(
            modifier = Modifier.padding(top = 8.dp),
            title = stringResource(Res.string.calium_library_tracking_placeholder_title),
            message = stringResource(Res.string.calium_library_tracking_placeholder_message),
        )
    }
}
