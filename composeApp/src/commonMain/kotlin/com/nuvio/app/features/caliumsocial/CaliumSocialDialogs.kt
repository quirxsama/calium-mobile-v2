package com.nuvio.app.features.caliumsocial

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_social_cancel
import nuvio.composeapp.generated.resources.calium_social_clear_all_confirm
import nuvio.composeapp.generated.resources.calium_social_clear_all_message
import nuvio.composeapp.generated.resources.calium_social_clear_all_title
import org.jetbrains.compose.resources.stringResource

/**
 * Confirmation for `DELETE /api/notifications`.
 *
 * Matches the original Calium mobile flow: clearing is permanent, so it is never fired
 * straight from a toolbar action. The social screen owns [visible]; the repository owner calls
 * [CaliumSocialRepository.clearAllNotifications] only after [onConfirm].
 */
@Composable
internal fun CaliumClearNotificationsDialog(
    visible: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    error: String? = null,
) {
    if (!visible) return
    DialogSurface(
        onDismissRequest = { if (!busy) onDismiss() },
        title = stringResource(Res.string.calium_social_clear_all_title),
        message = stringResource(Res.string.calium_social_clear_all_message),
    ) {
        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.nuvio.colors.danger,
            )
        }
        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.calium_social_cancel),
                style = DialogButtonStyle.Secondary,
                enabled = !busy,
                onClick = onDismiss,
            )
            DialogButton(
                text = stringResource(Res.string.calium_social_clear_all_confirm),
                style = DialogButtonStyle.Destructive,
                enabled = !busy,
                loading = busy,
                onClick = onConfirm,
            )
        }
    }
}
