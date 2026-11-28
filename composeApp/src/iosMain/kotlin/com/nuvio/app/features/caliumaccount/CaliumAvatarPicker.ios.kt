package com.nuvio.app.features.caliumaccount

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode
import platform.UIKit.UIDocumentPickerViewController
import platform.darwin.NSObject
import platform.posix.SEEK_END
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.rewind

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberCaliumAvatarPicker(
    onResult: (Result<ByteArray>) -> Unit,
): () -> Unit {
    val presenter = LocalUIViewController.current
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    val delegate = remember {
        object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(
                controller: UIDocumentPickerViewController,
                didPickDocumentsAtURLs: List<*>,
            ) {
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return
                scope.launch {
                    val result = withContext(Dispatchers.Default) {
                        val accessed = url.startAccessingSecurityScopedResource()
                        try {
                            runCatching {
                                readCaliumAvatarFile(requireNotNull(url.path))
                            }
                        } finally {
                            if (accessed) url.stopAccessingSecurityScopedResource()
                        }
                    }
                    latestResult.value(result)
                }
            }
        }
    }
    return {
        val picker = UIDocumentPickerViewController(
            documentTypes = listOf("public.image"),
            inMode = UIDocumentPickerMode.UIDocumentPickerModeImport,
        )
        picker.delegate = delegate
        picker.allowsMultipleSelection = false
        presenter.presentViewController(picker, true, null)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun readCaliumAvatarFile(path: String): ByteArray {
    val file = fopen(path, "rb") ?: throw CaliumAvatarUnreadableException()
    return try {
        check(fseek(file, 0, SEEK_END) == 0)
        val size = ftell(file)
        if (size <= 0) throw CaliumAvatarUnreadableException()
        if (size > CaliumAvatarMaxBytes.toLong()) throw CaliumAvatarTooLargeException()
        rewind(file)
        ByteArray(size.toInt()).also { bytes ->
            bytes.usePinned {
                check(fread(it.addressOf(0), 1.convert(), bytes.size.convert(), file).toInt() == bytes.size)
            }
        }
    } finally {
        fclose(file)
    }
}
