package com.nuvio.app.features.caliumaccount

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.calium_lists_add_title
import nuvio.composeapp.generated.resources.calium_lists_back
import nuvio.composeapp.generated.resources.calium_lists_close
import nuvio.composeapp.generated.resources.calium_lists_create
import nuvio.composeapp.generated.resources.calium_lists_creating
import nuvio.composeapp.generated.resources.calium_lists_delete
import nuvio.composeapp.generated.resources.calium_lists_delete_confirm
import nuvio.composeapp.generated.resources.calium_lists_description
import nuvio.composeapp.generated.resources.calium_lists_detail_failed
import nuvio.composeapp.generated.resources.calium_lists_edit
import nuvio.composeapp.generated.resources.calium_lists_empty
import nuvio.composeapp.generated.resources.calium_lists_error
import nuvio.composeapp.generated.resources.calium_lists_guest
import nuvio.composeapp.generated.resources.calium_lists_items_count
import nuvio.composeapp.generated.resources.calium_lists_load_failed
import nuvio.composeapp.generated.resources.calium_lists_name
import nuvio.composeapp.generated.resources.calium_lists_name_required
import nuvio.composeapp.generated.resources.calium_lists_new
import nuvio.composeapp.generated.resources.calium_lists_no_candidates
import nuvio.composeapp.generated.resources.calium_lists_no_titles
import nuvio.composeapp.generated.resources.calium_lists_private_badge
import nuvio.composeapp.generated.resources.calium_lists_public
import nuvio.composeapp.generated.resources.calium_lists_public_badge
import nuvio.composeapp.generated.resources.calium_lists_remove
import nuvio.composeapp.generated.resources.calium_lists_retry
import nuvio.composeapp.generated.resources.calium_lists_save
import nuvio.composeapp.generated.resources.calium_lists_saving
import nuvio.composeapp.generated.resources.calium_lists_title
import org.jetbrains.compose.resources.stringResource

private sealed interface CaliumListsScreen {
    data object Lists : CaliumListsScreen
    data object Create : CaliumListsScreen
    data class Detail(val id: String) : CaliumListsScreen
    data class Edit(val summary: CaliumListSummary) : CaliumListsScreen
    data class Picker(val id: String, val existing: Set<String>) : CaliumListsScreen
    data class ConfirmDelete(val id: String, val name: String) : CaliumListsScreen
}

private data class CaliumListCandidate(
    val animeId: String,
    val name: String,
    val poster: String?,
)

/** Library header entry: opens the account-bound Calium lists dialog. */
@Composable
internal fun CaliumLibraryListsButton() {
    var open by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ListAlt,
            contentDescription = stringResource(Res.string.calium_lists_title),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (open) {
        CaliumListsDialog(onDismiss = { open = false })
    }
}

@Composable
internal fun CaliumListsDialog(onDismiss: () -> Unit) {
    val components = CaliumAccountRuntime.components ?: return
    val authState by components.auth.state.collectAsStateWithLifecycle()
    val listsState by components.lists.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf<CaliumListsScreen>(CaliumListsScreen.Lists) }
    var working by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    val fallbackActionError = stringResource(Res.string.calium_lists_error)

    LaunchedEffect(authState.status) {
        if (authState.status == CaliumSessionStatus.SignedIn) {
            components.lists.refresh(force = true)
        }
    }

    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.calium_lists_title),
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            when (authState.status) {
                CaliumSessionStatus.SignedIn -> when (val current = screen) {
                    CaliumListsScreen.Lists -> ListsPage(
                        state = listsState,
                        actionError = actionError,
                        onRetry = { scope.launch { components.lists.refresh(force = true) } },
                        onCreate = {
                            actionError = null
                            screen = CaliumListsScreen.Create
                        },
                        onOpen = {
                            actionError = null
                            screen = CaliumListsScreen.Detail(it)
                        },
                        onClose = onDismiss,
                    )
                    CaliumListsScreen.Create -> CreateListPage(
                        components = components,
                        onBack = { screen = CaliumListsScreen.Lists },
                        onCreated = {
                            actionError = null
                            screen = CaliumListsScreen.Lists
                        },
                        onClose = onDismiss,
                    )
                    is CaliumListsScreen.Detail -> DetailPage(
                        components = components,
                        listId = current.id,
                        working = working,
                        actionError = actionError,
                        onWorkingChange = { working = it },
                        onError = { actionError = it },
                        onBack = {
                            actionError = null
                            screen = CaliumListsScreen.Lists
                        },
                        onAddTitle = { existing ->
                            actionError = null
                            screen = CaliumListsScreen.Picker(current.id, existing)
                        },
                        onDeleteList = { name ->
                            actionError = null
                            screen = CaliumListsScreen.ConfirmDelete(current.id, name)
                        },
                        onEdit = { summary ->
                            actionError = null
                            screen = CaliumListsScreen.Edit(summary)
                        },
                        onClose = onDismiss,
                    )
                    is CaliumListsScreen.Edit -> EditListPage(
                        components = components,
                        summary = current.summary,
                        onBack = { screen = CaliumListsScreen.Detail(current.summary.id) },
                        onSaved = { screen = CaliumListsScreen.Detail(current.summary.id) },
                        onClose = onDismiss,
                    )
                    is CaliumListsScreen.Picker -> PickerPage(
                        components = components,
                        listId = current.id,
                        existing = current.existing,
                        working = working,
                        actionError = actionError,
                        onWorkingChange = { working = it },
                        onError = { actionError = it },
                        onAdded = {
                            actionError = null
                            screen = CaliumListsScreen.Detail(current.id)
                        },
                        onBack = {
                            actionError = null
                            screen = CaliumListsScreen.Detail(current.id)
                        },
                        onClose = onDismiss,
                    )
                    is CaliumListsScreen.ConfirmDelete -> ConfirmDeletePage(
                        name = current.name,
                        working = working,
                        actionError = actionError,
                        onCancel = {
                            actionError = null
                            screen = CaliumListsScreen.Detail(current.id)
                        },
                        onConfirm = {
                            working = true
                            actionError = null
                            scope.launch {
                                val result = components.lists.deleteList(current.id)
                                working = false
                                if (result.isSuccess) {
                                    screen = CaliumListsScreen.Lists
                                } else {
                                    actionError = result.exceptionOrNull()?.message
                                        ?: fallbackActionError
                                }
                            }
                        },
                    )
                }
                CaliumSessionStatus.Expired,
                CaliumSessionStatus.SignedOut -> GuestPage(onClose = onDismiss)
                CaliumSessionStatus.Loading -> LoadingPage()
            }
        }
    }
}

@Composable
private fun ListsPage(
    state: CaliumListsState,
    actionError: String?,
    onRetry: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onClose: () -> Unit,
) {
    when (state) {
        CaliumListsState.Loading -> LoadingPage()
        CaliumListsState.SignedOut -> Text(
            text = stringResource(Res.string.calium_lists_guest),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is CaliumListsState.Error -> Text(
            text = state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.nuvio.colors.danger,
        )
        is CaliumListsState.Loaded -> {
            if (state.lists.isEmpty()) {
                Text(
                    text = stringResource(Res.string.calium_lists_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.lists.forEach { list ->
                    ListRow(list = list, onClick = { onOpen(list.id) })
                }
            }
        }
    }
    actionError?.let { message ->
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.nuvio.colors.danger,
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    DialogButtons {
        DialogButton(
            text = stringResource(Res.string.calium_lists_close),
            onClick = onClose,
        )
        if (state is CaliumListsState.Error) {
            DialogButton(
                text = stringResource(Res.string.calium_lists_retry),
                onClick = onRetry,
                style = DialogButtonStyle.Primary,
            )
        }
        DialogButton(
            text = stringResource(Res.string.calium_lists_new),
            onClick = onCreate,
            style = DialogButtonStyle.Primary,
            enabled = state !is CaliumListsState.SignedOut,
        )
    }
}

@Composable
private fun ListRow(
    list: CaliumListSummary,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = list.name,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(Res.string.calium_lists_items_count, list.itemCount) +
                    " · " + stringResource(
                    if (list.isPublic) {
                        Res.string.calium_lists_public_badge
                    } else {
                        Res.string.calium_lists_private_badge
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ListAlt,
            contentDescription = null,
            tint = tokens.colors.textMuted,
        )
    }
}

@Composable
private fun CreateListPage(
    components: CaliumAccountComponents,
    onBack: () -> Unit,
    onCreated: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var isPublic by rememberSaveable { mutableStateOf(true) }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val requiredMessage = stringResource(Res.string.calium_lists_name_required)
    val fallbackMessage = stringResource(Res.string.calium_lists_error)
    val tokens = MaterialTheme.nuvio

    CaliumListTextField(
        value = name,
        onValueChange = { name = it },
        label = stringResource(Res.string.calium_lists_name),
        enabled = !creating,
    )
    Spacer(modifier = Modifier.height(10.dp))
    CaliumListTextField(
        value = description,
        onValueChange = { description = it },
        label = stringResource(Res.string.calium_lists_description),
        enabled = !creating,
        minLines = 2,
    )
    Spacer(modifier = Modifier.height(8.dp))
    PublicRow(
        checked = isPublic,
        enabled = !creating,
        onCheckedChange = { isPublic = it },
    )
    error?.let { message ->
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.danger,
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    DialogButtons {
        DialogButton(
            text = stringResource(Res.string.calium_lists_back),
            onClick = onBack,
            enabled = !creating,
        )
        DialogButton(
            text = stringResource(Res.string.calium_lists_close),
            onClick = onClose,
            enabled = !creating,
        )
        DialogButton(
            text = if (creating) {
                stringResource(Res.string.calium_lists_creating)
            } else {
                stringResource(Res.string.calium_lists_create)
            },
            onClick = {
                if (name.isBlank()) {
                    error = requiredMessage
                    return@DialogButton
                }
                creating = true
                error = null
                scope.launch {
                    val result = components.lists.createList(
                        name = name.trim(),
                        description = description.trim().takeIf { it.isNotEmpty() },
                        isPublic = isPublic,
                    )
                    creating = false
                    if (result.isSuccess) {
                        onCreated()
                    } else {
                        error = result.exceptionOrNull()?.message ?: fallbackMessage
                    }
                }
            },
            style = DialogButtonStyle.Primary,
            enabled = !creating,
            loading = creating,
        )
    }
}

@Composable
private fun DetailPage(
    components: CaliumAccountComponents,
    listId: String,
    working: Boolean,
    actionError: String?,
    onWorkingChange: (Boolean) -> Unit,
    onError: (String?) -> Unit,
    onBack: () -> Unit,
    onAddTitle: (Set<String>) -> Unit,
    onDeleteList: (String) -> Unit,
    onEdit: (CaliumListSummary) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var detail by remember(listId) { mutableStateOf<CaliumListDetail?>(null) }
    var loading by remember(listId) { mutableStateOf(true) }
    var loadError by remember(listId) { mutableStateOf<String?>(null) }
    var reload by remember(listId) { mutableStateOf(0) }
    val fallbackMessage = stringResource(Res.string.calium_lists_detail_failed)
    val tokens = MaterialTheme.nuvio

    LaunchedEffect(listId, reload) {
        loading = true
        loadError = null
        components.lists.detail(listId)
            .onSuccess { detail = it }
            .onFailure { loadError = it.message ?: fallbackMessage }
        loading = false
    }

    when {
        loading -> LoadingPage()
        loadError != null -> Text(
            text = loadError.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.danger,
        )
        detail != null -> {
            val current = detail!!
            Text(
                text = current.summary.name,
                style = MaterialTheme.typography.titleMedium,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            current.summary.description?.takeIf { it.isNotBlank() }?.let { text ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textMuted,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(Res.string.calium_lists_items_count, current.summary.itemCount) +
                    " · " + stringResource(
                    if (current.summary.isPublic) {
                        Res.string.calium_lists_public_badge
                    } else {
                        Res.string.calium_lists_private_badge
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (current.entries.isEmpty()) {
                Text(
                    text = stringResource(Res.string.calium_lists_no_titles),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                current.entries.forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = entry.name,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                            color = tokens.colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = {
                                if (working) return@IconButton
                                onWorkingChange(true)
                                onError(null)
                                scope.launch {
                                    val result = components.lists.removeItem(listId, entry.animeId)
                                    onWorkingChange(false)
                                    if (result.isSuccess) {
                                        reload += 1
                                    } else {
                                        onError(result.exceptionOrNull()?.message)
                                    }
                                }
                            },
                            enabled = !working,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = stringResource(Res.string.calium_lists_remove),
                                tint = tokens.colors.textMuted,
                            )
                        }
                    }
                }
            }
            actionError?.let { message ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.danger,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            DialogButtons {
                DialogButton(
                    text = stringResource(Res.string.calium_lists_back),
                    onClick = onBack,
                )
                DialogButton(
                    text = stringResource(Res.string.calium_lists_edit),
                    onClick = { onEdit(current.summary) },
                    enabled = !working,
                )
                DialogButton(
                    text = stringResource(Res.string.calium_lists_delete),
                    onClick = { onDeleteList(current.summary.name) },
                    style = DialogButtonStyle.Destructive,
                    enabled = !working,
                )
                DialogButton(
                    text = stringResource(Res.string.calium_lists_add_title),
                    onClick = { onAddTitle(current.entries.map { it.animeId }.toSet()) },
                    style = DialogButtonStyle.Primary,
                    enabled = !working,
                )
            }
        }
    }
}

@Composable
private fun EditListPage(
    components: CaliumAccountComponents,
    summary: CaliumListSummary,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(summary.id) { mutableStateOf(summary.name) }
    var description by rememberSaveable(summary.id) { mutableStateOf(summary.description.orEmpty()) }
    var isPublic by rememberSaveable(summary.id) { mutableStateOf(summary.isPublic) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val requiredMessage = stringResource(Res.string.calium_lists_name_required)
    val fallbackMessage = stringResource(Res.string.calium_lists_error)
    val tokens = MaterialTheme.nuvio

    CaliumListTextField(
        value = name,
        onValueChange = { name = it },
        label = stringResource(Res.string.calium_lists_name),
        enabled = !saving,
    )
    Spacer(modifier = Modifier.height(10.dp))
    CaliumListTextField(
        value = description,
        onValueChange = { description = it },
        label = stringResource(Res.string.calium_lists_description),
        enabled = !saving,
        minLines = 2,
    )
    Spacer(modifier = Modifier.height(8.dp))
    PublicRow(
        checked = isPublic,
        enabled = !saving,
        onCheckedChange = { isPublic = it },
    )
    error?.let { message ->
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.danger,
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    DialogButtons {
        DialogButton(
            text = stringResource(Res.string.calium_lists_back),
            onClick = onBack,
            enabled = !saving,
        )
        DialogButton(
            text = stringResource(Res.string.calium_lists_close),
            onClick = onClose,
            enabled = !saving,
        )
        DialogButton(
            text = if (saving) {
                stringResource(Res.string.calium_lists_saving)
            } else {
                stringResource(Res.string.calium_lists_save)
            },
            onClick = {
                if (name.isBlank()) {
                    error = requiredMessage
                    return@DialogButton
                }
                saving = true
                error = null
                scope.launch {
                    val result = components.lists.updateList(
                        listId = summary.id,
                        name = name.trim(),
                        description = description.trim().takeIf { it.isNotEmpty() },
                        isPublic = isPublic,
                    )
                    saving = false
                    if (result.isSuccess) {
                        onSaved()
                    } else {
                        error = result.exceptionOrNull()?.message ?: fallbackMessage
                    }
                }
            },
            style = DialogButtonStyle.Primary,
            enabled = !saving,
            loading = saving,
        )
    }
}

@Composable
private fun PickerPage(
    components: CaliumAccountComponents,
    listId: String,
    existing: Set<String>,
    working: Boolean,
    actionError: String?,
    onWorkingChange: (Boolean) -> Unit,
    onError: (String?) -> Unit,
    onAdded: () -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var candidates by remember(listId) { mutableStateOf<List<CaliumListCandidate>?>(null) }
    val tokens = MaterialTheme.nuvio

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

    val available = candidates
    when {
        available == null -> LoadingPage()
        available.isEmpty() -> Text(
            text = stringResource(Res.string.calium_lists_no_candidates),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> available.forEach { candidate ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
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
                IconButton(
                    onClick = {
                        if (working) return@IconButton
                        onWorkingChange(true)
                        onError(null)
                        scope.launch {
                            val result = components.lists.addItem(
                                listId = listId,
                                animeId = candidate.animeId,
                                name = candidate.name,
                                poster = candidate.poster,
                            )
                            onWorkingChange(false)
                            if (result.isSuccess) {
                                onAdded()
                            } else {
                                onError(result.exceptionOrNull()?.message)
                            }
                        }
                    },
                    enabled = !working,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(Res.string.calium_lists_add_title),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
    actionError?.let { message ->
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.danger,
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    DialogButtons {
        DialogButton(
            text = stringResource(Res.string.calium_lists_back),
            onClick = onBack,
            enabled = !working,
        )
        DialogButton(
            text = stringResource(Res.string.calium_lists_close),
            onClick = onClose,
            enabled = !working,
        )
    }
}

@Composable
private fun ConfirmDeletePage(
    name: String,
    working: Boolean,
    actionError: String?,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Text(
        text = stringResource(Res.string.calium_lists_delete_confirm, name),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    actionError?.let { message ->
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.nuvio.colors.danger,
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    DialogButtons {
        DialogButton(
            text = stringResource(Res.string.action_cancel),
            onClick = onCancel,
            enabled = !working,
        )
        DialogButton(
            text = stringResource(Res.string.calium_lists_delete),
            onClick = onConfirm,
            style = DialogButtonStyle.Destructive,
            enabled = !working,
            loading = working,
        )
    }
}

@Composable
private fun GuestPage(onClose: () -> Unit) {
    Text(
        text = stringResource(Res.string.calium_lists_guest),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(8.dp))
    DialogButtons {
        DialogButton(
            text = stringResource(Res.string.calium_lists_close),
            onClick = onClose,
        )
    }
}

@Composable
private fun LoadingPage() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        NuvioLoadingIndicator()
    }
}

@Composable
internal fun PublicRow(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(Res.string.calium_lists_public),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.colors.textPrimary,
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = tokens.colors.onAccent,
                checkedTrackColor = tokens.colors.accent,
                uncheckedThumbColor = tokens.colors.textMuted,
                uncheckedTrackColor = tokens.colors.borderDefault,
            ),
        )
    }
}

@Composable
internal fun CaliumListTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = minLines == 1,
        minLines = minLines,
        label = { Text(label) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            disabledContainerColor = MaterialTheme.colorScheme.surface,
        ),
    )
}
