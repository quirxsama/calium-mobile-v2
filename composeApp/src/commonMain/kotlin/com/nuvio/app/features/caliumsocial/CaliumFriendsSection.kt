package com.nuvio.app.features.caliumsocial

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.party.CaliumTextField
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_social_cancel_request
import nuvio.composeapp.generated.resources.calium_social_follow
import nuvio.composeapp.generated.resources.calium_social_friends_and_following
import nuvio.composeapp.generated.resources.calium_social_hub_friends_empty_message
import nuvio.composeapp.generated.resources.calium_social_hub_query_too_short
import nuvio.composeapp.generated.resources.calium_social_hub_no_results_message
import nuvio.composeapp.generated.resources.calium_social_hub_search_people
import nuvio.composeapp.generated.resources.calium_social_no_friends
import nuvio.composeapp.generated.resources.calium_social_no_results
import nuvio.composeapp.generated.resources.calium_social_search_action
import nuvio.composeapp.generated.resources.calium_social_search_hint
import nuvio.composeapp.generated.resources.calium_social_unfollow
import org.jetbrains.compose.resources.stringResource

/**
 * Friends segment: user search first, then the merged friends/following list.
 *
 * The empty result label is only written once [CaliumSocialUiState.completedSearchQuery]
 * matches the term in the field, so a slow or failed request is never reported as "no users".
 */
internal fun LazyListScope.caliumFriendsSection(
    maxWidth: Dp,
    state: CaliumSocialUiState,
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onFollow: (CaliumSocialUser) -> Unit,
    onUnfollow: (CaliumSocialUser) -> Unit,
    openProfile: ((String) -> Unit)?,
    searchFocus: FocusRequester,
    searchFocusSignal: Int,
    initialLoading: Boolean,
) {
    val term = query.trim()

    item(key = "friends_search") {
        CaliumSocialHubWidth(maxWidth = maxWidth) {
            LaunchedEffect(searchFocusSignal) {
                if (searchFocusSignal > 0) searchFocus.requestFocus()
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CaliumTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = stringResource(Res.string.calium_social_search_hint),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFocus),
                    imeAction = ImeAction.Search,
                    onSend = onSearch,
                )
                IconButton(
                    enabled = !state.busy && !state.searching && term.length >= 2,
                    onClick = onSearch,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(Res.string.calium_social_search_action),
                        tint = MaterialTheme.nuvio.colors.textSecondary,
                    )
                }
                if (state.searching) {
                    NuvioLoadingIndicator(size = 18.dp)
                }
            }
        }
    }

    if (term.length < 2) {
        item(key = "friends_title") {
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                CaliumSocialSectionTitle(
                    title = stringResource(Res.string.calium_social_friends_and_following),
                    count = state.friends.size,
                )
            }
        }
        if (term.isNotEmpty()) {
            item(key = "friends_query_short") {
                CaliumSocialHubWidth(maxWidth = maxWidth) {
                    Text(
                        text = stringResource(Res.string.calium_social_hub_query_too_short),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.nuvio.colors.textMuted,
                    )
                }
            }
        }
        when {
            initialLoading -> item(key = "friends_skeleton") {
                CaliumSocialHubWidth(maxWidth = maxWidth) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        repeat(3) { CaliumSocialSkeletonRow() }
                    }
                }
            }

            state.friends.isEmpty() && !state.loading -> item(key = "friends_empty") {
                CaliumSocialHubWidth(maxWidth = maxWidth) {
                    CaliumSocialEmptyCard(
                        title = stringResource(Res.string.calium_social_no_friends),
                        message = stringResource(
                            Res.string.calium_social_hub_friends_empty_message,
                        ),
                        actionLabel = stringResource(
                            Res.string.calium_social_hub_search_people,
                        ),
                        onAction = { searchFocus.requestFocus() },
                    )
                }
            }

            else -> items(
                count = state.friends.size,
                key = { index -> "friend_${state.friends[index].id.ifBlank { state.friends[index].username }}" },
            ) { index ->
                val user = state.friends[index]
                CaliumSocialHubWidth(maxWidth = maxWidth) {
                    CaliumFriendshipRow(
                        user = user,
                        actionLabel = stringResource(Res.string.calium_social_unfollow),
                        actionEnabled = !state.busy,
                        openProfile = openProfile,
                        onClick = { onUnfollow(user) },
                    )
                }
            }
        }
        return
    }

    // A search term is active: results replace the list, but only a settled request may be empty.
    if (state.searching) {
        item(key = "search_skeleton") {
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(2) { CaliumSocialSkeletonRow() }
                }
            }
        }
        return
    }

    if (state.completedSearchQuery != term) {
        // Either the request failed (the screen-level error card owns the retry) or it has not
        // started yet. Neither is an empty result.
        return
    }

    if (state.searchResults.isEmpty()) {
        item(key = "search_empty") {
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                CaliumSocialEmptyCard(
                    title = stringResource(Res.string.calium_social_no_results),
                    message = stringResource(Res.string.calium_social_hub_no_results_message),
                )
            }
        }
        return
    }

    items(
        count = state.searchResults.size,
        key = { index ->
            "search_${state.searchResults[index].id.ifBlank { state.searchResults[index].username }}"
        },
    ) { index ->
        val user = state.searchResults[index]
        val followState = CaliumFollowState.fromWire(user.followStatus)
        val label = when (followState) {
            CaliumFollowState.Following -> Res.string.calium_social_unfollow
            CaliumFollowState.Requested -> Res.string.calium_social_cancel_request
            else -> Res.string.calium_social_follow
        }
        CaliumSocialHubWidth(maxWidth = maxWidth) {
            CaliumFriendshipRow(
                user = user,
                actionLabel = stringResource(label),
                actionEnabled = !state.busy,
                openProfile = openProfile,
                onClick = {
                    if (followState == CaliumFollowState.Following ||
                        followState == CaliumFollowState.Requested
                    ) {
                        onUnfollow(user)
                    } else {
                        onFollow(user)
                    }
                },
            )
        }
    }
}

/**
 * One person row with a trailing text action. [CaliumSocialPersonRow] keeps the identity area
 * clickable for the profile route while this trailing slot owns the follow policy.
 */
@Composable
private fun CaliumFriendshipRow(
    user: CaliumSocialUser,
    actionLabel: String,
    actionEnabled: Boolean,
    openProfile: ((String) -> Unit)?,
    onClick: () -> Unit,
) {
    CaliumSocialPersonRow(
        user = user,
        openProfile = openProfile,
        actions = {
            TextButton(
                enabled = actionEnabled,
                onClick = onClick,
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.nuvio.colors.textSecondary,
                )
            }
        },
    )
}
