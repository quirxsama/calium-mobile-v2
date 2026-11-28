package com.nuvio.app.features.caliumcalendar

import com.nuvio.app.features.caliumcontent.CaliumCalendarDay
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class CaliumCalendarStatus {
    LOADING,
    READY,
    EMPTY,
    NOT_AVAILABLE,
    ERROR,
}

data class CaliumCalendarUiState(
    val status: CaliumCalendarStatus = CaliumCalendarStatus.LOADING,
    val days: List<CaliumCalendarDay> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * Reads the Calium release calendar from the installed content source.
 *
 * No fallback rows are synthesized: not-installed, empty, and failed are
 * distinct product states.
 */
object CaliumCalendarRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(CaliumCalendarUiState())
    val uiState: StateFlow<CaliumCalendarUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    fun load(force: Boolean = false) {
        val current = _uiState.value
        if (!force && (activeJob?.isActive == true || current.status == CaliumCalendarStatus.READY)) return

        val source = CaliumContentProvider.source
        if (source == null) {
            activeJob?.cancel()
            activeJob = null
            _uiState.value = CaliumCalendarUiState(
                status = CaliumCalendarStatus.NOT_AVAILABLE,
            )
            return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            _uiState.value = _uiState.value.copy(
                status = CaliumCalendarStatus.LOADING,
                errorMessage = null,
            )
            try {
                val calendar = source.calendar()
                val days = calendar.days.filter { it.items.isNotEmpty() }
                _uiState.value = CaliumCalendarUiState(
                    status = if (days.isEmpty()) {
                        CaliumCalendarStatus.EMPTY
                    } else {
                        CaliumCalendarStatus.READY
                    },
                    days = days,
                    errorMessage = null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _uiState.value = CaliumCalendarUiState(
                    status = CaliumCalendarStatus.ERROR,
                    errorMessage = error.message,
                )
            }
        }
    }

    fun retry() {
        load(force = true)
    }

    fun clear() {
        activeJob?.cancel()
        activeJob = null
        _uiState.value = CaliumCalendarUiState()
    }
}
