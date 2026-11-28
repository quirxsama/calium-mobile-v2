package com.nuvio.app.features.caliumaccount

import androidx.compose.runtime.Composable

/**
 * Platform image picker for the Calium avatar upload.
 *
 * The callback receives the raw bytes of one picked image. Implementations stop reading at
 * [CaliumAvatarMaxBytes] so an oversized file never reaches the avatar rules or the request
 * body; the common layer detects the format from the bytes.
 */
@Composable
internal expect fun rememberCaliumAvatarPicker(
    onResult: (Result<ByteArray>) -> Unit,
): () -> Unit

/** The picked file exceeds the server's 5 MB avatar cap. */
internal class CaliumAvatarTooLargeException :
    Exception("The selected image is larger than 5 MB.")

/** The picked file could not be opened or was empty. */
internal class CaliumAvatarUnreadableException :
    Exception("The selected image could not be read.")
