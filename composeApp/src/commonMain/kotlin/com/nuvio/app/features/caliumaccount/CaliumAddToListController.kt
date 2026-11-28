package com.nuvio.app.features.caliumaccount

/**
 * Account-fencing helper for the add-to-list sheet. The opaque Calium title is passed straight
 * through to the existing list repository; this controller only prevents a sheet opened for one
 * Calium account from writing into another account after a switch.
 */
internal fun caliumAddToListAccountMatches(
    openedAccountId: String?,
    currentAccountId: String?,
): Boolean = openedAccountId != null && openedAccountId == currentAccountId

/**
 * Result of the sheet's inline "new list" flow.
 *
 * The create and the add are two server calls, so they can succeed independently. Reporting them
 * separately is what lets the sheet show the real state after a partial failure: the list exists
 * from that moment on, only the title is still missing.
 */
internal sealed interface CaliumCreateAddOutcome {
    /** The list was created and the title is in it. */
    data class Added(val list: CaliumListSummary) : CaliumCreateAddOutcome

    /**
     * The list exists but the title is not in it. Retrying must add to [list] and must not create
     * another list.
     */
    data class CreatedNotAdded(
        val list: CaliumListSummary,
        val error: String?,
    ) : CaliumCreateAddOutcome

    /** Nothing was created. */
    data class CreateFailed(val error: String?) : CaliumCreateAddOutcome

    /** The sheet belongs to a different Calium account now; nothing was written. */
    data object AccountChanged : CaliumCreateAddOutcome
}

internal class CaliumAddToListController(
    private val lists: CaliumListsRepository,
    private val currentAccountId: () -> String?,
) {
    data class OpenState(val accountId: String?)

    fun openState(): OpenState = OpenState(currentAccountId())

    fun isAccountCurrent(state: OpenState): Boolean =
        caliumAddToListAccountMatches(state.accountId, currentAccountId())

    suspend fun add(
        state: OpenState,
        listId: String,
        animeId: String,
        animeName: String,
        poster: String?,
    ): Result<Unit> {
        if (!isAccountCurrent(state)) return accountChanged()
        return lists.addItem(
            listId = listId,
            animeId = animeId,
            name = animeName,
            poster = poster,
        )
    }

    /**
     * Creates a list and puts [animeId] in it. The account fence is checked before the create and
     * again before the add, so the whole flow cannot move into another Calium account.
     */
    suspend fun createListAndAdd(
        state: OpenState,
        name: String,
        description: String?,
        isPublic: Boolean,
        animeId: String,
        animeName: String,
        poster: String?,
    ): CaliumCreateAddOutcome {
        if (!isAccountCurrent(state)) return CaliumCreateAddOutcome.AccountChanged
        val created = lists.createList(
            name = name,
            description = description,
            isPublic = isPublic,
        )
        val list = created.getOrElse { error ->
            return CaliumCreateAddOutcome.CreateFailed(error.message)
        }
        if (!isAccountCurrent(state)) return CaliumCreateAddOutcome.AccountChanged
        val added = lists.addItem(
            listId = list.id,
            animeId = animeId,
            name = animeName,
            poster = poster,
        )
        return if (added.isSuccess) {
            CaliumCreateAddOutcome.Added(list)
        } else {
            CaliumCreateAddOutcome.CreatedNotAdded(list, added.exceptionOrNull()?.message)
        }
    }

    suspend fun remove(
        state: OpenState,
        listId: String,
        animeId: String,
    ): Result<Unit> {
        if (!isAccountCurrent(state)) return accountChanged()
        return lists.removeItem(listId, animeId)
    }

    private fun accountChanged(): Result<Unit> = Result.failure(
        CaliumAccountException.Unauthorized("Calium account changed."),
    )
}
