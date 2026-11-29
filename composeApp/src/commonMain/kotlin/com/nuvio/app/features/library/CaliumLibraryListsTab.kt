package com.nuvio.app.features.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.caliumaccount.CaliumAccountComponents
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import com.nuvio.app.features.caliumaccount.CaliumLikedListsState
import com.nuvio.app.features.caliumaccount.CaliumListDetail
import com.nuvio.app.features.caliumaccount.CaliumListEntry
import com.nuvio.app.features.caliumaccount.CaliumListSummary
import com.nuvio.app.features.caliumaccount.CaliumListTextField
import com.nuvio.app.features.caliumaccount.CaliumListsState
import com.nuvio.app.features.caliumaccount.CaliumSessionStatus
import com.nuvio.app.features.caliumaccount.caliumAccountMessage
import com.nuvio.app.features.caliumaccount.PublicRow
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private sealed interface CaliumListsPage {
    data object Overview : CaliumListsPage
    data class Detail(val listId: String) : CaliumListsPage
    data class Form(val summary: CaliumListSummary?) : CaliumListsPage
    data class Picker(val listId: String, val existing: Set<String>) : CaliumListsPage
}

private enum class CaliumListsSection {
    Mine,
    Liked,
}

private data class CaliumListCandidate(
    val animeId: String,
    val name: String,
    val poster: String?,
)

/**
 * Library "Lists" tab for the signed-in Calium account.
 *
 * Server-authoritative my-lists (no local list store), with the same actions the account lane
 * exposes: create, rename/description/privacy, add/remove a title and delete. The surface is
 * shared by the Library tab and [com.nuvio.app.features.caliumaccount.CaliumListsDialog], so both
 * entry points render identical Nuvio chrome.
 *
 * Public lists of other people stay on the social profile (see `CaliumPublicProfileScreen`);
 * this surface reads `GET /api/lists`, the owner-gated `GET /api/lists/{id}`, and the optional
 * `GET /api/lists/liked` feed.
 *
 * A server without the liked route is an explicit [CaliumLikedListsState.Unavailable] state with
 * retry, never an empty list. Liked rows open the existing `CaliumListRoute` detail; returning to
 * Library refreshes the liked feed so an unlike made on the detail screen is reflected.
 */
@Composable
internal fun CaliumLibraryListsTab(
    modifier: Modifier = Modifier,
    onOpenTitle: ((LibraryItem) -> Unit)? = null,
    onOpenList: ((String) -> Unit)? = null,
) {
    CaliumListsSurface(
        modifier = modifier,
        showOverviewHeader = false,
        onOpenTitle = onOpenTitle,
        onOpenList = onOpenList,
    )
}

@Composable
internal fun CaliumListsSurface(
    modifier: Modifier = Modifier,
    showOverviewHeader: Boolean,
    onOpenTitle: ((LibraryItem) -> Unit)? = null,
    onOpenList: ((String) -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    enableInternalBack: Boolean = true,
) {
    val components = CaliumAccountRuntime.components
    if (components == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            HomeEmptyStateCard(
                modifier = Modifier.padding(16.dp),
                title = stringResource(Res.string.calium_lists_title),
                message = stringResource(Res.string.calium_lists_load_failed),
            )
        }
        return
    }

    val authState by components.auth.state.collectAsStateWithLifecycle()
    val listsState by components.lists.state.collectAsStateWithLifecycle()
    val likedState by components.lists.likedState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf<CaliumListsPage>(CaliumListsPage.Overview) }
    var sectionName by rememberSaveable { mutableStateOf(CaliumListsSection.Mine.name) }
    val section = remember(sectionName) {
        CaliumListsSection.entries.firstOrNull { it.name == sectionName }
            ?: CaliumListsSection.Mine
    }
    var likedActionError by remember { mutableStateOf<String?>(null) }
    var observedAccountId by remember { mutableStateOf<String?>(null) }
    val unlikeFailedMessage = stringResource(Res.string.calium_lists_unlike_failed)
    val signedIn = authState.status == CaliumSessionStatus.SignedIn
    val accountId = authState.user?.id

    LaunchedEffect(accountId, signedIn) {
        if (observedAccountId != null && observedAccountId != accountId) {
            page = CaliumListsPage.Overview
            sectionName = CaliumListsSection.Mine.name
            likedActionError = null
        }
        observedAccountId = accountId
        if (signedIn) components.lists.refresh(force = true)
    }

    ScreenActivityEffect(accountId, signedIn, section) { active ->
        if (active && signedIn && section == CaliumListsSection.Liked) {
            components.lists.refreshLiked(force = true)
        }
    }

    PlatformBackHandler(enabled = enableInternalBack && page !is CaliumListsPage.Overview) {
        page = when (val current = page) {
            CaliumListsPage.Overview -> CaliumListsPage.Overview
            is CaliumListsPage.Detail -> CaliumListsPage.Overview
            is CaliumListsPage.Form -> current.summary?.let { CaliumListsPage.Detail(it.id) }
                ?: CaliumListsPage.Overview
            is CaliumListsPage.Picker -> CaliumListsPage.Detail(current.listId)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        when (val current = page) {
            CaliumListsPage.Overview -> OverviewPage(
                state = listsState,
                signedIn = signedIn,
                showHeader = showOverviewHeader,
                onClose = onClose,
                onRefresh = { scope.launch { components.lists.refresh(force = true) } },
                onCreate = { page = CaliumListsPage.Form(null) },
                onOpen = { page = CaliumListsPage.Detail(it) },
                section = section,
                onSectionSelected = {
                    likedActionError = null
                    sectionName = it.name
                },
                likedState = likedState,
                likedActionError = likedActionError,
                onRefreshLiked = {
                    likedActionError = null
                    scope.launch { components.lists.refreshLiked(force = true) }
                },
                onUnlikeLiked = { listId ->
                    likedActionError = null
                    scope.launch {
                        components.lists.unlikeLikedList(listId).onFailure { error ->
                            likedActionError = error.caliumAccountMessage(unlikeFailedMessage)
                        }
                    }
                },
                onOpenLiked = onOpenList,
            )

            is CaliumListsPage.Detail -> DetailPage(
                components = components,
                listId = current.listId,
                onBack = { page = CaliumListsPage.Overview },
                onEdit = { page = CaliumListsPage.Form(it) },
                onDeleted = {
                    page = CaliumListsPage.Overview
                    scope.launch { components.lists.refresh(force = true) }
                },
                onAddTitle = { existing -> page = CaliumListsPage.Picker(current.listId, existing) },
                onOpenTitle = onOpenTitle,
            )

            is CaliumListsPage.Form -> FormPage(
                components = components,
                summary = current.summary,
                onBack = {
                    page = current.summary?.let { CaliumListsPage.Detail(it.id) }
                        ?: CaliumListsPage.Overview
                },
                onSaved = { saved ->
                    page = current.summary?.let { CaliumListsPage.Detail(saved.id) }
                        ?: CaliumListsPage.Overview
                },
            )

            is CaliumListsPage.Picker -> PickerPage(
                components = components,
                listId = current.listId,
                existing = current.existing,
                onBack = { page = CaliumListsPage.Detail(current.listId) },
                onAdded = { page = CaliumListsPage.Detail(current.listId) },
            )
        }
    }
}

@Composable
private fun OverviewPage(
    state: CaliumListsState,
    signedIn: Boolean,
    showHeader: Boolean,
    onClose: (() -> Unit)?,
    onRefresh: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    section: CaliumListsSection,
    onSectionSelected: (CaliumListsSection) -> Unit,
    likedState: CaliumLikedListsState,
    likedActionError: String?,
    onRefreshLiked: () -> Unit,
    onUnlikeLiked: (String) -> Unit,
    onOpenLiked: ((String) -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
        if (showHeader) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.calium_lists_title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.colors.textPrimary,
                )
                if (onClose != null) {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(Res.string.calium_lists_close),
                            tint = tokens.colors.textMuted,
                        )
                    }
                }
            }
        }
        ListsSectionToggle(
            selected = section,
            onSelected = onSectionSelected,
        )
        if (section == CaliumListsSection.Mine) {
            if (signedIn) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NuvioPrimaryButton(
                        text = stringResource(Res.string.calium_lists_new),
                        onClick = onCreate,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(Res.string.calium_lists_refresh),
                            tint = tokens.colors.textMuted,
                        )
                    }
                }
            }
            when (state) {
                CaliumListsState.Loading -> Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    NuvioLoadingIndicator()
                }

                CaliumListsState.SignedOut -> CenteredCard(
                    title = stringResource(Res.string.calium_lists_title),
                    message = stringResource(Res.string.calium_lists_guest),
                )

                is CaliumListsState.Error -> CenteredCard(
                    title = stringResource(Res.string.calium_lists_load_failed),
                    message = state.message.ifBlank {
                        stringResource(Res.string.calium_lists_load_failed)
                    },
                    actionLabel = stringResource(Res.string.calium_lists_retry),
                    onAction = onRefresh,
                )

                is CaliumListsState.Loaded -> {
                    if (state.lists.isEmpty()) {
                        CenteredCard(
                            title = stringResource(Res.string.calium_lists_title),
                            message = stringResource(Res.string.calium_lists_empty),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(state.lists, key = { it.id }) { list ->
                                OwnedListCard(list = list, onClick = { onOpen(list.id) })
                            }
                        }
                    }
                }
            }
        } else {
            LikedListsContent(
                state = likedState,
                signedIn = signedIn,
                actionError = likedActionError,
                onRefresh = onRefreshLiked,
                onUnlike = onUnlikeLiked,
                onOpen = onOpenLiked,
            )
        }
    }
}

@Composable
private fun ListsSectionToggle(
    selected: CaliumListsSection,
    onSelected: (CaliumListsSection) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(
            label = stringResource(Res.string.calium_lists_section_mine),
            selected = selected == CaliumListsSection.Mine,
            onClick = { onSelected(CaliumListsSection.Mine) },
        )
        Chip(
            label = stringResource(Res.string.calium_lists_section_liked),
            selected = selected == CaliumListsSection.Liked,
            onClick = { onSelected(CaliumListsSection.Liked) },
        )
    }
}

@Composable
private fun ColumnScope.LikedListsContent(
    state: CaliumLikedListsState,
    signedIn: Boolean,
    actionError: String?,
    onRefresh: () -> Unit,
    onUnlike: (String) -> Unit,
    onOpen: ((String) -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    when {
        !signedIn -> CenteredCard(
            title = stringResource(Res.string.calium_lists_section_liked),
            message = stringResource(Res.string.calium_lists_guest),
        )

        state is CaliumLikedListsState.SignedOut -> Box(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            NuvioLoadingIndicator()
        }

        state is CaliumLikedListsState.Loading -> Box(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            NuvioLoadingIndicator()
        }

        state is CaliumLikedListsState.Unavailable -> CenteredCard(
            title = stringResource(Res.string.calium_lists_section_liked),
            message = stringResource(Res.string.calium_lists_liked_unavailable),
            actionLabel = stringResource(Res.string.calium_lists_retry),
            onAction = onRefresh,
        )

        state is CaliumLikedListsState.Error -> CenteredCard(
            title = stringResource(Res.string.calium_lists_liked_load_failed),
            message = state.message.ifBlank {
                stringResource(Res.string.calium_lists_liked_load_failed)
            },
            actionLabel = stringResource(Res.string.calium_lists_retry),
            onAction = onRefresh,
        )

        state is CaliumLikedListsState.Loaded -> {
            val loaded = state
            if (loaded.lists.isEmpty()) {
                CenteredCard(
                    title = stringResource(Res.string.calium_lists_section_liked),
                    message = stringResource(Res.string.calium_lists_liked_empty),
                    actionLabel = stringResource(Res.string.calium_lists_refresh),
                    onAction = onRefresh,
                )
            } else {
                actionError?.takeIf { it.isNotBlank() }?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.danger,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(loaded.lists, key = { it.id }) { list ->
                        LikedListCard(
                            list = list,
                            busy = loaded.busyListId == list.id,
                            enabled = loaded.busyListId == null,
                            onOpen = onOpen?.let { callback -> { callback(list.id) } },
                            onUnlike = { onUnlike(list.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.CenteredCard(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier.fillMaxWidth().weight(1f),
        contentAlignment = Alignment.Center,
    ) {
        HomeEmptyStateCard(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            title = title,
            message = message,
            actionLabel = actionLabel,
            onActionClick = onAction,
        )
    }
}

@Composable
private fun OwnedListCard(
    list: CaliumListSummary,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        shape = tokens.shapes.compactCard,
        color = tokens.colors.surfaceCard,
        contentColor = tokens.colors.textPrimary,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(tokens.shapes.compactCard)
                    .background(tokens.colors.accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ListAlt,
                    contentDescription = null,
                    tint = tokens.colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = list.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                list.description?.takeIf { it.isNotBlank() }?.let { description ->
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ListMetaRow(
                    itemCount = list.itemCount,
                    likeCount = list.likeCount,
                    isPublic = list.isPublic,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = tokens.colors.textMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ListMetaRow(
    itemCount: Int,
    likeCount: Int,
    isPublic: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(Res.string.calium_lists_items_count, itemCount),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
        )
        Text(
            text = "·",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
        )
        Text(
            text = stringResource(Res.string.calium_lists_likes_count, likeCount),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
        )
        Text(
            text = "·",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
        )
        Icon(
            imageVector = if (isPublic) Icons.Rounded.Public else Icons.Rounded.Lock,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = stringResource(
                if (isPublic) {
                    Res.string.calium_lists_public_badge
                } else {
                    Res.string.calium_lists_private_badge
                },
            ),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
        )
    }
}

@Composable
private fun LikedListCard(
    list: CaliumListSummary,
    busy: Boolean,
    enabled: Boolean,
    onOpen: (() -> Unit)?,
    onUnlike: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        modifier = Modifier.clickable(enabled = onOpen != null) { onOpen?.invoke() },
        shape = tokens.shapes.compactCard,
        color = tokens.colors.surfaceCard,
        contentColor = tokens.colors.textPrimary,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LikedOwnerAvatar(
                imageUrl = list.ownerAvatarUrl,
                name = list.ownerName ?: list.name,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = list.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                likedOwnerLabel(list)?.let { owner ->
                    Text(
                        text = owner,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                list.description?.takeIf { it.isNotBlank() }?.let { description ->
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ListMetaRow(
                    itemCount = list.itemCount,
                    likeCount = list.likeCount,
                    isPublic = true,
                )
            }
            IconButton(onClick = onUnlike, enabled = enabled) {
                if (busy) {
                    NuvioLoadingIndicator(size = 18.dp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = stringResource(Res.string.calium_lists_unlike),
                        tint = tokens.colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LikedOwnerAvatar(
    imageUrl: String?,
    name: String,
) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(tokens.colors.surfaceElevated),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.trim().take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleSmall,
            color = tokens.colors.textPrimary,
        )
        imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

private fun likedOwnerLabel(list: CaliumListSummary): String? {
    val name = list.ownerDisplayName?.takeIf { it.isNotBlank() }
    val username = list.ownerUsername?.takeIf { it.isNotBlank() }
    return when {
        name != null && username != null -> "$name · @$username"
        username != null -> "@$username"
        else -> name
    }
}

@Composable
private fun DetailPage(
    components: CaliumAccountComponents,
    listId: String,
    onBack: () -> Unit,
    onEdit: (CaliumListSummary) -> Unit,
    onDeleted: () -> Unit,
    onAddTitle: (Set<String>) -> Unit,
    onOpenTitle: ((LibraryItem) -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    var detail by remember(listId) { mutableStateOf<CaliumListDetail?>(null) }
    var loading by remember(listId) { mutableStateOf(true) }
    var error by remember(listId) { mutableStateOf<String?>(null) }
    var reload by remember(listId) { mutableStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val fallback = stringResource(Res.string.calium_lists_error)

    LaunchedEffect(listId, reload) {
        loading = true
        error = null
        components.lists.detail(listId)
            .onSuccess { detail = it }
            .onFailure { error = it.message ?: fallback }
        loading = false
    }

    Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Res.string.calium_lists_back),
                    tint = tokens.colors.textMuted,
                )
            }
            Text(
                text = detail?.summary?.name?.takeIf { it.isNotBlank() }
                    ?: stringResource(Res.string.calium_lists_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            detail?.let { loaded ->
                if (loaded.isOwner) {
                    IconButton(
                        onClick = { onEdit(loaded.summary) },
                        enabled = !working,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(Res.string.calium_lists_edit),
                            tint = tokens.colors.textMuted,
                        )
                    }
                    IconButton(
                        onClick = { confirmDelete = true },
                        enabled = !working,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = stringResource(Res.string.calium_lists_delete),
                            tint = tokens.colors.textMuted,
                        )
                    }
                }
            }
        }

        when {
            loading && detail == null -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                NuvioLoadingIndicator()
            }

            detail == null -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                HomeEmptyStateCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    title = stringResource(Res.string.calium_lists_detail_failed),
                    message = error ?: fallback,
                    actionLabel = stringResource(Res.string.calium_lists_retry),
                    onActionClick = { reload += 1 },
                )
            }

            else -> {
                val loaded = detail!!
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "calium-list-header") {
                        NuvioListHeaderCard(loaded.summary)
                    }
                    item(key = "calium-list-add") {
                        NuvioPrimaryButton(
                            text = stringResource(Res.string.calium_lists_add_title),
                            onClick = { onAddTitle(loaded.entries.map { it.animeId }.toSet()) },
                            enabled = loaded.isOwner && !working,
                        )
                    }
                    error?.takeIf { it.isNotBlank() }?.let { message ->
                        item(key = "calium-list-error") {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.colors.danger,
                            )
                        }
                    }
                    if (loaded.entries.isEmpty()) {
                        item(key = "calium-list-empty") {
                            HomeEmptyStateCard(
                                title = stringResource(Res.string.calium_lists_no_titles),
                                message = stringResource(Res.string.calium_lists_no_titles_message),
                            )
                        }
                    } else {
                        items(loaded.entries, key = { it.animeId }) { entry ->
                            CaliumListEntryRow(
                                name = entry.name,
                                poster = entry.poster,
                                open = if (entry.animeId.isNotBlank()) {
                                    onOpenTitle?.let { callback ->
                                        { callback(caliumListLibraryItem(entry)) }
                                    }
                                } else {
                                    null
                                },
                                removeEnabled = loaded.isOwner && !working,
                                onRemove = {
                                    working = true
                                    error = null
                                    scope.launch {
                                        components.lists.removeItem(listId, entry.animeId)
                                            .onSuccess { reload += 1 }
                                            .onFailure { error = it.message ?: fallback }
                                        working = false
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    val summary = detail?.summary
    NuvioStatusModal(
        title = stringResource(Res.string.calium_lists_delete),
        message = stringResource(
            Res.string.calium_lists_delete_confirm,
            summary?.name.orEmpty(),
        ),
        isVisible = confirmDelete && summary != null,
        isBusy = deleting,
        destructive = true,
        confirmText = stringResource(Res.string.calium_lists_delete),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            val id = summary?.id
            if (id != null && !deleting) {
                deleting = true
                scope.launch {
                    val result = components.lists.deleteList(id)
                    deleting = false
                    confirmDelete = false
                    if (result.isSuccess) {
                        onDeleted()
                    } else {
                        error = result.exceptionOrNull()?.message ?: fallback
                    }
                }
            }
        },
        onDismiss = { if (!deleting) confirmDelete = false },
    )
}

@Composable
private fun NuvioListHeaderCard(summary: CaliumListSummary) {
    val tokens = MaterialTheme.nuvio
    Surface(
        shape = tokens.shapes.card,
        color = tokens.colors.surface,
        contentColor = tokens.colors.textPrimary,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(tokens.spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            summary.description?.takeIf { it.isNotBlank() }?.let { description ->
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textSecondary,
                )
            }
            ListMetaRow(
                itemCount = summary.itemCount,
                likeCount = summary.likeCount,
                isPublic = summary.isPublic,
            )
        }
    }
}

@Composable
private fun CaliumListEntryRow(
    name: String,
    poster: String?,
    open: (() -> Unit)?,
    removeEnabled: Boolean,
    onRemove: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    if (open != null) {
        Surface(
            onClick = open,
            shape = tokens.shapes.compactCard,
            color = tokens.colors.surfaceCard,
            contentColor = tokens.colors.textPrimary,
        ) {
            CaliumListEntryContent(
                name = name,
                poster = poster,
                removeEnabled = removeEnabled,
                onRemove = onRemove,
            )
        }
    } else {
        Surface(
            shape = tokens.shapes.compactCard,
            color = tokens.colors.surfaceCard,
            contentColor = tokens.colors.textPrimary,
        ) {
            CaliumListEntryContent(
                name = name,
                poster = poster,
                removeEnabled = removeEnabled,
                onRemove = onRemove,
            )
        }
    }
}

@Composable
private fun CaliumListEntryContent(
    name: String,
    poster: String?,
    removeEnabled: Boolean,
    onRemove: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth().padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 52.dp, height = 72.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tokens.colors.surfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ListAlt,
                contentDescription = null,
                tint = tokens.colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
            poster?.takeIf { it.isNotBlank() }?.let { imageUrl ->
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Text(
            text = name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = tokens.colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onRemove, enabled = removeEnabled) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = stringResource(Res.string.calium_lists_remove),
                tint = tokens.colors.textMuted,
            )
        }
    }
}

@Composable
private fun FormPage(
    components: CaliumAccountComponents,
    summary: CaliumListSummary?,
    onBack: () -> Unit,
    onSaved: (CaliumListSummary) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    val editing = summary != null
    val key = summary?.id ?: "new"
    var name by rememberSaveable(key) { mutableStateOf(summary?.name.orEmpty()) }
    var description by rememberSaveable(key) { mutableStateOf(summary?.description.orEmpty()) }
    var isPublic by rememberSaveable(key) { mutableStateOf(summary?.isPublic ?: true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val requiredMessage = stringResource(Res.string.calium_lists_name_required)
    val fallback = stringResource(Res.string.calium_lists_error)

    Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, enabled = !saving) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Res.string.calium_lists_back),
                    tint = tokens.colors.textMuted,
                )
            }
            Text(
                text = stringResource(
                    if (editing) Res.string.calium_lists_edit else Res.string.calium_lists_new,
                ),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.colors.textPrimary,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CaliumListTextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(Res.string.calium_lists_name),
                enabled = !saving,
            )
            CaliumListTextField(
                value = description,
                onValueChange = { description = it },
                label = stringResource(Res.string.calium_lists_description),
                enabled = !saving,
                minLines = 2,
            )
            PublicRow(
                checked = isPublic,
                enabled = !saving,
                onCheckedChange = { isPublic = it },
            )
            error?.takeIf { it.isNotBlank() }?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.danger,
                )
            }
            NuvioPrimaryButton(
                text = stringResource(
                    when {
                        saving && editing -> Res.string.calium_lists_saving
                        saving -> Res.string.calium_lists_creating
                        editing -> Res.string.calium_lists_save
                        else -> Res.string.calium_lists_create
                    },
                ),
                enabled = !saving,
                onClick = {
                    val trimmedName = name.trim()
                    when {
                        saving -> Unit
                        trimmedName.isEmpty() -> error = requiredMessage
                        else -> {
                            saving = true
                            error = null
                            scope.launch {
                                val trimmedDescription = description.trim().takeIf { it.isNotEmpty() }
                                val result = if (summary != null) {
                                    components.lists.updateList(
                                        listId = summary.id,
                                        name = trimmedName,
                                        description = trimmedDescription,
                                        isPublic = isPublic,
                                    )
                                } else {
                                    components.lists.createList(
                                        name = trimmedName,
                                        description = trimmedDescription,
                                        isPublic = isPublic,
                                    )
                                }
                                saving = false
                                result
                                    .onSuccess(onSaved)
                                    .onFailure { error = it.message ?: fallback }
                            }
                        }
                    }
                },
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PickerPage(
    components: CaliumAccountComponents,
    listId: String,
    existing: Set<String>,
    onBack: () -> Unit,
    onAdded: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    var candidates by remember(listId) { mutableStateOf<List<CaliumListCandidate>?>(null) }
    var addingId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val fallback = stringResource(Res.string.calium_lists_error)

    LaunchedEffect(listId, existing) {
        val merged = LinkedHashMap<String, CaliumListCandidate>()
        components.sync.favoriteSnapshot().forEach { favorite ->
            merged.putIfAbsent(
                favorite.id,
                CaliumListCandidate(favorite.id, favorite.name, favorite.poster),
            )
        }
        components.sync.historySnapshot().forEach { history ->
            merged.putIfAbsent(
                history.animeId,
                CaliumListCandidate(history.animeId, history.animeName, history.poster),
            )
        }
        candidates = merged.values
            .filter { it.animeId !in existing }
            .sortedBy { it.name.lowercase() }
    }

    Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, enabled = addingId == null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Res.string.calium_lists_back),
                    tint = tokens.colors.textMuted,
                )
            }
            Text(
                text = stringResource(Res.string.calium_lists_add_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.colors.textPrimary,
            )
        }

        val available = candidates
        when {
            available == null -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                NuvioLoadingIndicator()
            }

            available.isEmpty() -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                HomeEmptyStateCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    title = stringResource(Res.string.calium_lists_no_candidates),
                    message = stringResource(Res.string.calium_lists_no_candidates_message),
                )
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (error != null) {
                    item(key = "calium-picker-error") {
                        Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.danger,
                        )
                    }
                }
                items(available, key = { it.animeId }) { candidate ->
                    Surface(
                        onClick = {
                            if (addingId == null) {
                                addingId = candidate.animeId
                                error = null
                                scope.launch {
                                    components.lists.addItem(
                                        listId = listId,
                                        animeId = candidate.animeId,
                                        name = candidate.name,
                                        poster = candidate.poster,
                                    ).onSuccess { onAdded() }
                                        .onFailure { error = it.message ?: fallback }
                                    addingId = null
                                }
                            }
                        },
                        enabled = addingId == null,
                        shape = tokens.shapes.compactCard,
                        color = tokens.colors.surfaceCard,
                        contentColor = tokens.colors.textPrimary,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = candidate.name,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                                color = tokens.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (addingId == candidate.animeId) {
                                NuvioLoadingIndicator(size = 18.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(Res.string.calium_lists_add_title),
                                    tint = tokens.colors.accent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun caliumListLibraryItem(entry: CaliumListEntry): LibraryItem {
    val animeId = CaliumContentIds.animeId(entry.animeId) ?: entry.animeId
    return LibraryItem(
        id = CaliumContentIds.contentId(animeId),
        type = "series",
        name = entry.name,
        poster = entry.poster,
        savedAtEpochMs = 0L,
    )
}
