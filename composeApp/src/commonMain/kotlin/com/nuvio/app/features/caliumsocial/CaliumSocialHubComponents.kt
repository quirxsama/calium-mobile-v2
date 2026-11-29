package com.nuvio.app.features.caliumsocial

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.SkeletonBlock
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_social_hub_guest_action
import nuvio.composeapp.generated.resources.calium_social_hub_guest_description
import nuvio.composeapp.generated.resources.calium_social_hub_guest_title
import nuvio.composeapp.generated.resources.calium_social_hub_refresh
import nuvio.composeapp.generated.resources.calium_social_hub_retry
import nuvio.composeapp.generated.resources.calium_social_hub_tab_activity
import nuvio.composeapp.generated.resources.calium_social_hub_tab_friends
import nuvio.composeapp.generated.resources.calium_social_error
import nuvio.composeapp.generated.resources.calium_social_public_rooms_unavailable
import nuvio.composeapp.generated.resources.calium_social_search_action
import nuvio.composeapp.generated.resources.calium_social_title
import nuvio.composeapp.generated.resources.party_error_ended
import nuvio.composeapp.generated.resources.party_error_not_found
import nuvio.composeapp.generated.resources.party_error_rate_limited
import nuvio.composeapp.generated.resources.party_error_removed
import nuvio.composeapp.generated.resources.party_sign_in_required
import org.jetbrains.compose.resources.stringResource

private val SegmentInset = 4.dp

/**
 * Centred reading column for the social hub. Below 560 dp the column is the screen width,
 * above it the content stops growing so a tablet does not stretch a friend row edge to edge.
 */
@Composable
internal fun CaliumSocialHubWidth(
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val width = caliumSocialHubContentWidth(maxWidth)
    val gutter = MaterialTheme.nuvio.spacing.screenHorizontal
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = width)
                .fillMaxWidth()
                .padding(horizontal = gutter),
            content = content,
        )
    }
}

/**
 * Screen header for the hub. The back arrow only exists when a call site pushes the screen;
 * the tab entry passes `onBack = null`. Search and refresh are omitted in the guest state so
 * no endpoint is reached before sign-in.
 */
@Composable
internal fun CaliumSocialHubHeaderBar(
    maxWidth: Dp,
    onBack: (() -> Unit)?,
    onSearch: (() -> Unit)?,
    onRefresh: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    Box(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(tokens.colors.background)
                .nuvioConsumePointerEvents(),
        )
        CaliumSocialHubWidth(maxWidth = maxWidth) {
            NuvioScreenHeader(
                title = stringResource(Res.string.calium_social_title),
                onBack = onBack,
                actions = {
                    if (onSearch != null) {
                        IconButton(onClick = onSearch) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = stringResource(
                                    Res.string.calium_social_search_action,
                                ),
                                tint = tokens.colors.textSecondary,
                            )
                        }
                    }
                    if (onRefresh != null) {
                        IconButton(onClick = onRefresh) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(
                                    Res.string.calium_social_hub_refresh,
                                ),
                                tint = tokens.colors.textSecondary,
                            )
                        }
                    }
                },
            )
        }
    }
}

/**
 * Guest state of the social tab: title, the account requirement and one primary action.
 * Nothing else is composed, so the surface cannot fire a social or room request while the
 * session is missing.
 */
@Composable
internal fun CaliumSocialGuestScreen(
    onBack: (() -> Unit)?,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenWidth = this.maxWidth
        NuvioScreen {
            stickyHeader {
                CaliumSocialHubHeaderBar(
                    maxWidth = screenWidth,
                    onBack = onBack,
                    onSearch = null,
                    onRefresh = null,
                )
            }
            item {
                CaliumSocialHubWidth(maxWidth = screenWidth) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.colors.surfaceCard, tokens.shapes.card)
                            .padding(tokens.spacing.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = tokens.colors.textMuted,
                            modifier = Modifier.size(tokens.icons.lg),
                        )
                        Text(
                            text = stringResource(Res.string.calium_social_hub_guest_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.colors.textPrimary,
                        )
                        Text(
                            text = stringResource(Res.string.calium_social_hub_guest_description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.colors.textSecondary,
                        )
                        NuvioPrimaryButton(
                            text = stringResource(Res.string.calium_social_hub_guest_action),
                            onClick = onSignIn,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Friends | Activity switcher. Counts come from the same state the lists read; the selected
 * pill animates its surface instead of sliding a measured indicator, which keeps the control
 * correct at every width without depending on a layout pass.
 */
@Composable
internal fun CaliumSocialSegmentBar(
    selected: CaliumSocialHubSegment,
    friendsCount: Int,
    activityCount: Int,
    onSelect: (CaliumSocialHubSegment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, tokens.shapes.chip)
            .padding(SegmentInset)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(SegmentInset),
    ) {
        CaliumSocialSegmentItem(
            label = stringResource(Res.string.calium_social_hub_tab_friends),
            count = friendsCount,
            selected = selected == CaliumSocialHubSegment.Friends,
            onClick = { onSelect(CaliumSocialHubSegment.Friends) },
            modifier = Modifier.weight(1f),
        )
        CaliumSocialSegmentItem(
            label = stringResource(Res.string.calium_social_hub_tab_activity),
            count = activityCount,
            selected = selected == CaliumSocialHubSegment.Activity,
            onClick = { onSelect(CaliumSocialHubSegment.Activity) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CaliumSocialSegmentItem(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val background by animateColorAsState(
        targetValue = if (selected) tokens.colors.surfaceElevated else Color.Transparent,
        animationSpec = tween(
            durationMillis = tokens.motion.normalMillis,
            easing = tokens.motion.standard,
        ),
        label = "social_segment_background",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) tokens.colors.textPrimary else tokens.colors.textSecondary,
        animationSpec = tween(
            durationMillis = tokens.motion.normalMillis,
            easing = tokens.motion.standard,
        ),
        label = "social_segment_content",
    )
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .background(background, tokens.shapes.chip)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = tokens.spacing.controlGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (count > 0) {
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) tokens.colors.accent else tokens.colors.textMuted,
                maxLines = 1,
            )
        }
    }
}

/** Section title with an optional trailing action ("All rooms") and a count. */
@Composable
internal fun CaliumSocialSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (count != null && count > 0) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
            )
        }
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                enabled = actionEnabled,
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (actionEnabled) tokens.colors.accent else tokens.colors.textDisabled,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Inline failure with a retry, scoped to the source that failed. */
@Composable
internal fun CaliumSocialInlineError(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    retryEnabled: Boolean = true,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, tokens.shapes.compactCard)
            .padding(horizontal = tokens.spacing.cardPaddingCompact, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.danger,
        )
        TextButton(
            onClick = onRetry,
            enabled = retryEnabled,
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
        ) {
            Text(
                text = stringResource(Res.string.calium_social_hub_retry),
                style = MaterialTheme.typography.labelMedium,
                color = if (retryEnabled) tokens.colors.accent else tokens.colors.textDisabled,
            )
        }
    }
}

/** Empty state with one real action. */
@Composable
internal fun CaliumSocialEmptyCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    HomeEmptyStateCard(
        title = title,
        message = message,
        modifier = modifier,
        actionLabel = actionLabel,
        onActionClick = onAction,
    )
}

/** Thin indeterminate refresh bar. It only animates while the screen is visible. */
@Composable
internal fun CaliumSocialRefreshBar(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val tokens = MaterialTheme.nuvio
    val barHeight = tokens.borders.hairline * 3
    val active = LocalScreenActive.current
    val progress = if (active) {
        val transition = rememberInfiniteTransition(label = "social_refresh")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 1_200,
                    easing = tokens.motion.decelerate,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "social_refresh_progress",
        )
        value
    } else {
        0.4f
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
            .background(tokens.colors.surfaceElevated),
    ) {
        val travel = (this.maxWidth - this.maxWidth * 0.34f).coerceAtLeast(0.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth(0.34f)
                .fillMaxHeight()
                .offset(x = travel * progress)
                .background(tokens.colors.accent),
        )
    }
}

/** Skeleton row used for the first load of a list that has no content yet. */
@Composable
internal fun CaliumSocialSkeletonRow(modifier: Modifier = Modifier) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, tokens.shapes.compactCard)
            .padding(tokens.spacing.cardPaddingCompact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
    ) {
        SkeletonBlock(width = 40.dp, height = 40.dp, cornerRadius = 20.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SkeletonBlock(modifier = Modifier.fillMaxWidth(0.55f), height = 14.dp)
            SkeletonBlock(modifier = Modifier.fillMaxWidth(0.32f), height = 11.dp)
        }
    }
}

/** Skeleton for the Together block while the hub has not settled yet. */
@Composable
internal fun CaliumSocialTogetherSkeleton(modifier: Modifier = Modifier) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
    ) {
        SkeletonBlock(modifier = Modifier.fillMaxWidth(0.28f), height = 16.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap)) {
            repeat(2) {
                SkeletonBlock(
                    modifier = Modifier.weight(1f),
                    height = 132.dp,
                    cornerRadius = 14.dp,
                )
            }
        }
    }
}

/** Small filled dot with no meaning of its own: every use is paired with text. */
@Composable
internal fun CaliumSocialUnreadDot(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(7.dp)
            .background(MaterialTheme.nuvio.colors.accent, CircleShape),
    )
}

/**
 * Localized text for a typed repository error. The repositories also carry a Turkish
 * `errorDetail` for logging; it is never rendered, so an English UI cannot show Turkish copy.
 */
@Composable
internal fun caliumSocialErrorText(error: CaliumRoomError): String = when (error) {
    CaliumRoomError.Unauthorized -> stringResource(Res.string.party_sign_in_required)
    CaliumRoomError.NotFound -> stringResource(Res.string.party_error_not_found)
    CaliumRoomError.Forbidden -> stringResource(Res.string.party_error_removed)
    CaliumRoomError.Ended -> stringResource(Res.string.party_error_ended)
    CaliumRoomError.RateLimited -> stringResource(Res.string.party_error_rate_limited)
    CaliumRoomError.Unsupported -> stringResource(Res.string.calium_social_public_rooms_unavailable)
    else -> stringResource(Res.string.calium_social_error)
}
