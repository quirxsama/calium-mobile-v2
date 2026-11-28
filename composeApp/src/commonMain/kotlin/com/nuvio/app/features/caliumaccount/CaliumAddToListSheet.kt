package com.nuvio.app.features.caliumaccount

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.calium_lists_add_sheet_account_changed
import nuvio.composeapp.generated.resources.calium_lists_add_sheet_create_add
import nuvio.composeapp.generated.resources.calium_lists_add_sheet_created_add_failed
import nuvio.composeapp.generated.resources.calium_lists_add_sheet_empty
import nuvio.composeapp.generated.resources.calium_lists_add_sheet_guest
import nuvio.composeapp.generated.resources.calium_lists_add_sheet_retry_add
import nuvio.composeapp.generated.resources.calium_lists_add_sheet_sign_in_hint
import nuvio.composeapp.generated.resources.calium_lists_add_title
import nuvio.composeapp.generated.resources.calium_lists_add_title_sheet
import nuvio.composeapp.generated.resources.calium_lists_close
import nuvio.composeapp.generated.resources.calium_lists_description
import nuvio.composeapp.generated.resources.calium_lists_error
import nuvio.composeapp.generated.resources.calium_lists_items_count
import nuvio.composeapp.generated.resources.calium_lists_load_failed
import nuvio.composeapp.generated.resources.calium_lists_name
import nuvio.composeapp.generated.resources.calium_lists_name_required
import nuvio.composeapp.generated.resources.calium_lists_new
import nuvio.composeapp.generated.resources.calium_lists_open_account
import nuvio.composeapp.generated.resources.calium_lists_remove_from_list
import nuvio.composeapp.generated.resources.calium_lists_retry
import nuvio.composeapp.generated.resources.compose_calium_account_not_configured
import org.jetbrains.compose.resources.stringResource

/**
 * Reusable "add this title to a Calium list" bottom sheet.
 *
 * The caller (Details screen, catalog lane) owns the entry point and passes the **opaque raw
 * Calium id** (strip the `calium:` prefix), the title and an optional poster. This sheet only
 * shows the existing my-lists and writes through the account-bound [CaliumListsRepository]; it
 * never creates a second list store and never talks to the server directly.
 *
 * New list: the sheet carries the same inline "new list" affordance as the original Flutter
 * AddToListBottomSheet, so a title can be put into a brand-new list without leaving the sheet. It
 * is a real create (`POST /api/lists`) followed by a real add, and the two calls are reported
 * separately: if the list is created but the add fails, the list stays visible and the form keeps
 * offering "retry add" against that same list instead of creating a second one.
 *
 * Guest handling: pass [onOpenAccount] to route to the existing Account settings entry. When it
 * is null the sheet shows explicit sign-in copy instead. A sheet opened for one Calium account
 * is fenced: after an account switch it refuses to add and asks the caller to reopen.
 *
 * Exact call:
 * ```
 * CaliumAddToListSheet(
 *     animeId = CaliumContentIds.rawAnimeId(detail.id),
 *     animeName = detail.name,
 *     poster = detail.poster,
 *     onDismiss = { showAddToList = false },
 *     onOpenAccount = { navigateToAccountSettings() },
 * )
 * ```
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CaliumAddToListSheet(
    animeId: String,
    animeName: String,
    poster: String? = null,
    onDismiss: () -> Unit,
    onOpenAccount: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val closeLabel = stringResource(Res.string.calium_lists_close)
    val components = CaliumAccountRuntime.components
    if (components == null) {
        NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
            Column(modifier = Modifier.padding(horizontal = 12.dp)) {
                SheetHeader(animeName = animeName)
                SheetMessage(stringResource(Res.string.compose_calium_account_not_configured))
                NuvioBottomSheetActionRow(title = closeLabel, onClick = onDismiss)
            }
        }
        return
    }

    val authState by components.auth.state.collectAsStateWithLifecycle()
    val listsState by components.lists.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val tokens = MaterialTheme.nuvio
    val fallbackError = stringResource(Res.string.calium_lists_error)
    val nameRequired = stringResource(Res.string.calium_lists_name_required)
    val accountChangedMessage = stringResource(Res.string.calium_lists_add_sheet_account_changed)
    val controller = remember(components) {
        CaliumAddToListController(components.lists) { components.auth.currentUser()?.id }
    }
    var openedAccountId by remember(animeId) { mutableStateOf<String?>(null) }
    var addingListId by remember { mutableStateOf<String?>(null) }
    var addedListIds by remember(animeId) { mutableStateOf<Set<String>>(emptySet()) }
    var actionError by remember { mutableStateOf<String?>(null) }

    var newListOpen by remember(animeId) { mutableStateOf(false) }
    var newListName by rememberSaveable(animeId) { mutableStateOf("") }
    var newListDescription by rememberSaveable(animeId) { mutableStateOf("") }
    var newListPublic by rememberSaveable(animeId) { mutableStateOf(true) }
    var creatingList by remember { mutableStateOf(false) }
    var newListError by remember { mutableStateOf<String?>(null) }
    var createdList by remember { mutableStateOf<CaliumListSummary?>(null) }

    val currentAccountId = authState.user?.id
    val signedIn = authState.status == CaliumSessionStatus.SignedIn
    val accountChanged = openedAccountId != null && openedAccountId != currentAccountId

    fun resetNewListForm() {
        newListOpen = false
        newListName = ""
        newListDescription = ""
        newListPublic = true
        newListError = null
        createdList = null
    }

    fun submitNewList() {
        if (creatingList || addingListId != null) return
        val name = newListName.trim()
        if (name.isEmpty()) {
            newListError = nameRequired
            return
        }
        creatingList = true
        newListError = null
        scope.launch {
            val state = CaliumAddToListController.OpenState(openedAccountId)
            when (
                val outcome = controller.createListAndAdd(
                    state = state,
                    name = name,
                    description = newListDescription.trim().takeIf { it.isNotEmpty() },
                    isPublic = newListPublic,
                    animeId = animeId,
                    animeName = animeName,
                    poster = poster,
                )
            ) {
                is CaliumCreateAddOutcome.Added -> {
                    addedListIds = addedListIds + outcome.list.id
                    resetNewListForm()
                }
                is CaliumCreateAddOutcome.CreatedNotAdded -> {
                    createdList = outcome.list
                    newListError = outcome.error ?: fallbackError
                }
                is CaliumCreateAddOutcome.CreateFailed ->
                    newListError = outcome.error ?: fallbackError
                CaliumCreateAddOutcome.AccountChanged ->
                    actionError = accountChangedMessage
            }
            creatingList = false
        }
    }

    fun retryCreatedListAdd() {
        val pending = createdList ?: return
        if (creatingList) return
        creatingList = true
        newListError = null
        scope.launch {
            val state = CaliumAddToListController.OpenState(openedAccountId)
            val result = controller.add(state, pending.id, animeId, animeName, poster)
            if (result.isSuccess) {
                addedListIds = addedListIds + pending.id
                resetNewListForm()
            } else {
                newListError = result.exceptionOrNull()?.message ?: fallbackError
            }
            creatingList = false
        }
    }

    fun toggleList(listId: String, added: Boolean) {
        if (addingListId != null || creatingList) return
        actionError = null
        addingListId = listId
        scope.launch {
            val state = CaliumAddToListController.OpenState(openedAccountId)
            val result = if (added) {
                controller.remove(state, listId, animeId)
            } else {
                controller.add(state, listId, animeId, animeName, poster)
            }
            addingListId = null
            if (result.isSuccess) {
                addedListIds = if (added) addedListIds - listId else addedListIds + listId
                // Adding from the list row resolves a pending "created but not added" form.
                if (!added && createdList?.id == listId) {
                    resetNewListForm()
                }
            } else {
                actionError = result.exceptionOrNull()?.message ?: fallbackError
            }
        }
    }

    LaunchedEffect(signedIn, currentAccountId) {
        if (signedIn && currentAccountId != null) {
            if (openedAccountId == null) {
                openedAccountId = currentAccountId
            }
            if (openedAccountId == currentAccountId) {
                components.lists.refresh(force = true)
            }
        }
    }

    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .heightIn(max = 440.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(animeName = animeName)

            when {
                accountChanged -> SheetMessage(accountChangedMessage)
                !signedIn -> GuestContent(onOpenAccount = onOpenAccount, onDismiss = onDismiss)
                else -> {
                    NewListSection(
                        expanded = newListOpen,
                        busy = creatingList || addingListId != null,
                        creating = creatingList,
                        createdListName = createdList?.name,
                        name = newListName,
                        description = newListDescription,
                        isPublic = newListPublic,
                        error = newListError,
                        onToggle = {
                            if (newListOpen) {
                                resetNewListForm()
                            } else {
                                newListError = null
                                newListOpen = true
                            }
                        },
                        onNameChange = { newListName = it },
                        onDescriptionChange = { newListDescription = it },
                        onPublicChange = { newListPublic = it },
                        onCancel = { resetNewListForm() },
                        onSubmit = { submitNewList() },
                        onRetryAdd = { retryCreatedListAdd() },
                    )
                    ListsContent(
                        state = listsState,
                        addedListIds = addedListIds,
                        addingListId = addingListId,
                        actionsEnabled = !creatingList,
                        onRetry = { scope.launch { components.lists.refresh(force = true) } },
                        onToggle = { listId, added -> toggleList(listId, added) },
                    )
                }
            }

            actionError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.danger,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            NuvioBottomSheetActionRow(title = closeLabel, onClick = onDismiss)
        }
    }
}

/** My-lists block, shared by the normal sheet body. */
@Composable
private fun ListsContent(
    state: CaliumListsState,
    addedListIds: Set<String>,
    addingListId: String?,
    actionsEnabled: Boolean,
    onRetry: () -> Unit,
    onToggle: (listId: String, added: Boolean) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    when (state) {
        CaliumListsState.Loading,
        CaliumListsState.SignedOut -> SheetLoading()
        is CaliumListsState.Error -> {
            SheetMessage(state.message.ifBlank { stringResource(Res.string.calium_lists_load_failed) })
            NuvioBottomSheetActionRow(
                title = stringResource(Res.string.calium_lists_retry),
                onClick = onRetry,
            )
        }
        is CaliumListsState.Loaded -> {
            if (state.lists.isEmpty()) {
                Text(
                    text = stringResource(Res.string.calium_lists_add_sheet_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textMuted,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                )
            } else {
                state.lists.forEach { list ->
                    val added = list.id in addedListIds
                    val busy = addingListId == list.id
                    NuvioBottomSheetActionRow(
                        title = list.name,
                        onClick = { if (actionsEnabled) onToggle(list.id, added) },
                        trailingContent = {
                            Text(
                                text = stringResource(
                                    Res.string.calium_lists_items_count,
                                    list.itemCount,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.colors.textMuted,
                            )
                            IconButton(
                                onClick = { onToggle(list.id, added) },
                                enabled = actionsEnabled && addingListId == null,
                            ) {
                                if (busy) {
                                    NuvioLoadingIndicator(modifier = Modifier.size(18.dp))
                                } else {
                                    Icon(
                                        imageVector = if (added) {
                                            Icons.Rounded.Check
                                        } else {
                                            Icons.Rounded.Add
                                        },
                                        contentDescription = stringResource(
                                            if (added) {
                                                Res.string.calium_lists_remove_from_list
                                            } else {
                                                Res.string.calium_lists_add_title
                                            },
                                        ),
                                        tint = if (added) {
                                            tokens.colors.success
                                        } else {
                                            tokens.colors.accent
                                        },
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * Inline "new list" block: one row that expands into the name/description/public form.
 *
 * When [createdListName] is set the list already exists and only the title is missing, so the
 * fields are locked and the primary action retries the add against that list.
 */
@Composable
private fun NewListSection(
    expanded: Boolean,
    busy: Boolean,
    creating: Boolean,
    createdListName: String?,
    name: String,
    description: String,
    isPublic: Boolean,
    error: String?,
    onToggle: () -> Unit,
    onNameChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onPublicChange: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onSubmit: () -> Unit,
    onRetryAdd: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    NuvioBottomSheetActionRow(
        title = stringResource(Res.string.calium_lists_new),
        onClick = onToggle,
        icon = Icons.Rounded.Add,
        selected = expanded,
    )
    if (!expanded) return

    val fieldsEnabled = !busy && createdListName == null
    CaliumListTextField(
        value = name,
        onValueChange = onNameChange,
        label = stringResource(Res.string.calium_lists_name),
        enabled = fieldsEnabled,
    )
    Spacer(modifier = Modifier.height(8.dp))
    CaliumListTextField(
        value = description,
        onValueChange = onDescriptionChange,
        label = stringResource(Res.string.calium_lists_description),
        enabled = fieldsEnabled,
        minLines = 2,
    )
    Spacer(modifier = Modifier.height(6.dp))
    PublicRow(
        checked = isPublic,
        enabled = fieldsEnabled,
        onCheckedChange = onPublicChange,
    )
    if (createdListName != null) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(
                Res.string.calium_lists_add_sheet_created_add_failed,
                createdListName,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
        )
    }
    error?.let { message ->
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.danger,
        )
    }
    DialogButtons {
        DialogButton(
            text = stringResource(Res.string.action_cancel),
            onClick = onCancel,
            enabled = !creating,
        )
        if (createdListName != null) {
            DialogButton(
                text = stringResource(Res.string.calium_lists_add_sheet_retry_add),
                onClick = onRetryAdd,
                style = DialogButtonStyle.Primary,
                enabled = !creating,
                loading = creating,
            )
        } else {
            DialogButton(
                text = stringResource(Res.string.calium_lists_add_sheet_create_add),
                onClick = onSubmit,
                style = DialogButtonStyle.Primary,
                enabled = !creating,
                loading = creating,
            )
        }
    }
    Spacer(modifier = Modifier.height(6.dp))
}

@Composable
private fun SheetHeader(animeName: String) {
    val tokens = MaterialTheme.nuvio
    Text(
        text = stringResource(Res.string.calium_lists_add_title_sheet),
        style = MaterialTheme.typography.titleMedium,
        color = tokens.colors.textPrimary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
    )
    Text(
        text = animeName,
        style = MaterialTheme.typography.bodySmall,
        color = tokens.colors.textMuted,
        modifier = Modifier.padding(horizontal = 8.dp),
    )
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun GuestContent(onOpenAccount: (() -> Unit)?, onDismiss: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Text(
        text = stringResource(Res.string.calium_lists_add_sheet_guest),
        style = MaterialTheme.typography.bodyMedium,
        color = tokens.colors.textMuted,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
    )
    if (onOpenAccount != null) {
        val openAccount = onOpenAccount
        NuvioBottomSheetActionRow(
            title = stringResource(Res.string.calium_lists_open_account),
            onClick = {
                openAccount()
                onDismiss()
            },
        )
    } else {
        Text(
            text = stringResource(Res.string.calium_lists_add_sheet_sign_in_hint),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SheetMessage(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.textMuted,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
    )
}

@Composable
private fun SheetLoading() {
    NuvioLoadingIndicator(
        modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 24.dp)
            .size(32.dp),
    )
}
