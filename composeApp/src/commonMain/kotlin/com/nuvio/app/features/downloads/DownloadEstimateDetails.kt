package com.nuvio.app.features.downloads

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_download_available_storage
import nuvio.composeapp.generated.resources.calium_download_estimated_data
import nuvio.composeapp.generated.resources.calium_download_estimated_storage
import nuvio.composeapp.generated.resources.calium_download_insufficient_storage
import nuvio.composeapp.generated.resources.calium_download_unknown_size
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DownloadEstimateDetails(bytes: Long?, available: Long) {
    if (bytes == null) {
        Text(stringResource(Res.string.calium_download_unknown_size))
        return
    }
    Text(stringResource(Res.string.calium_download_estimated_storage, formatBytes(bytes)))
    Text(stringResource(Res.string.calium_download_estimated_data, formatBytes(bytes)))
    Text(stringResource(Res.string.calium_download_available_storage, formatBytes(available)))
    if (bytes > available) {
        Text(
            text = stringResource(Res.string.calium_download_insufficient_storage),
            color = MaterialTheme.colorScheme.error,
        )
    }
}
