package com.nuvio.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Counts above this render as "99+"; the exact count stays in the accessibility label. */
internal const val NavBadgeDisplayCap = 99

/** Display text for an unread badge; null keeps the badge off the bar entirely. */
internal fun navBadgeText(count: Int): String? = when {
    count <= 0 -> null
    count > NavBadgeDisplayCap -> "$NavBadgeDisplayCap+"
    else -> count.toString()
}

/** Tab label plus the exact unread count so assistive tech announces what the badge means. */
internal fun navTabDescription(label: String?, badgeCount: Int): String? = when {
    label == null -> null
    badgeCount > 0 -> "$label, $badgeCount"
    else -> label
}

/**
 * Applies the tab's accessible name on the same node as the selectable semantics, so the badge
 * count is announced once and the visible label is not duplicated by a child icon.
 */
internal fun Modifier.navTabSemantics(label: String?, badgeCount: Int): Modifier {
    val description = navTabDescription(label, badgeCount) ?: return this
    return semantics { this.contentDescription = description }
}

/**
 * Unread-count pill drawn on a nav item's icon corner. Uses theme accent/on-accent surfaces so
 * every palette keeps its contrast, and keeps a 16.dp minimum so a single digit stays circular.
 */
@Composable
internal fun NuvioNavBadge(
    count: Int,
    modifier: Modifier = Modifier,
) {
    val text = navBadgeText(count) ?: return
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = modifier
            .heightIn(min = 16.dp)
            .widthIn(min = 16.dp)
            .clip(CircleShape)
            .background(tokens.colors.accent),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = tokens.colors.onAccent,
            style = TextStyle(
                fontSize = 10.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}
