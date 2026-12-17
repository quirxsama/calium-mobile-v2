package com.nuvio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CaliumTvTabs(
    selected: AppScreenTab,
    active: Boolean,
    unread: Int,
    requester: FocusRequester = remember { FocusRequester() },
    onTabSelected: (AppScreenTab) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 12.dp).focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Calium", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Black,
            style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(end = 18.dp))
        AppScreenTab.entries.forEach { tab ->
            val label = when (tab) {
                AppScreenTab.Home -> stringResource(Res.string.compose_nav_home)
                AppScreenTab.Search -> stringResource(Res.string.compose_nav_search)
                AppScreenTab.Library -> stringResource(Res.string.compose_nav_library)
                AppScreenTab.Social -> stringResource(Res.string.calium_social_title) + if (unread > 0) " · $unread" else ""
                AppScreenTab.Settings -> stringResource(Res.string.compose_settings_page_root)
            }
            val current = tab == selected
            Text(
                text = label,
                color = if (current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
                    .then(if (current) Modifier.focusRequester(requester)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(9.dp)) else Modifier)
                    .clickable(enabled = active) { onTabSelected(tab) }
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            )
        }
    }
    LaunchedEffect(selected, active, requester) {
        if (active) requester.requestFocus()
    }
}
