package com.nuvio.app.features.caliumcalendar

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.format.formatReleaseDateWithoutYear
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioPosterCard
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.withVerticalBar
import com.nuvio.app.features.caliumcontent.CaliumCalendarDay
import com.nuvio.app.features.caliumcontent.CaliumCalendarItem
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.calium_calendar_empty_message
import nuvio.composeapp.generated.resources.calium_calendar_empty_title
import nuvio.composeapp.generated.resources.calium_calendar_error_message
import nuvio.composeapp.generated.resources.calium_calendar_error_title
import nuvio.composeapp.generated.resources.calium_calendar_title
import nuvio.composeapp.generated.resources.calium_calendar_today
import nuvio.composeapp.generated.resources.calium_calendar_tomorrow
import nuvio.composeapp.generated.resources.calium_calendar_unavailable_message
import nuvio.composeapp.generated.resources.calium_calendar_unavailable_title
import nuvio.composeapp.generated.resources.calium_calendar_yesterday
import org.jetbrains.compose.resources.stringResource

/**
 * Calium release calendar in the upstream Nuvio browse language.
 *
 * All rows come from the installed Calium content source. There is no add-on
 * fallback and no synthesized schedule. The day selector follows the Calium
 * mobile calendar: it opens on today's row and keeps that row centered in the
 * scrollable day strip.
 */
@Composable
fun CaliumCalendarScreen(
    onBack: () -> Unit,
    onOpenDetail: (MetaPreview) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val uiState by CaliumCalendarRepository.uiState.collectAsStateWithLifecycle()
    val tokens = MaterialTheme.nuvio

    LaunchedEffect(Unit) {
        CaliumCalendarRepository.load()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.background)
            .padding(top = tokens.spacing.screenTop),
    ) {
        NuvioScreenHeader(
            title = stringResource(Res.string.calium_calendar_title),
            modifier = Modifier.padding(horizontal = tokens.spacing.screenHorizontal),
            onBack = onBack,
        )

        when (uiState.status) {
            CaliumCalendarStatus.LOADING -> CaliumCalendarStatusBox(
                modifier = Modifier.weight(1f),
            ) {
                NuvioLoadingIndicator()
            }

            CaliumCalendarStatus.NOT_AVAILABLE -> CaliumCalendarStatusBox(
                modifier = Modifier.weight(1f),
            ) {
                HomeEmptyStateCard(
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(Res.string.calium_calendar_unavailable_title),
                    message = stringResource(Res.string.calium_calendar_unavailable_message),
                    actionLabel = stringResource(Res.string.action_retry),
                    onActionClick = CaliumCalendarRepository::retry,
                )
            }

            CaliumCalendarStatus.EMPTY -> CaliumCalendarStatusBox(
                modifier = Modifier.weight(1f),
            ) {
                HomeEmptyStateCard(
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(Res.string.calium_calendar_empty_title),
                    message = stringResource(Res.string.calium_calendar_empty_message),
                )
            }

            CaliumCalendarStatus.ERROR -> CaliumCalendarStatusBox(
                modifier = Modifier.weight(1f),
            ) {
                HomeEmptyStateCard(
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(Res.string.calium_calendar_error_title),
                    message = uiState.errorMessage
                        ?: stringResource(Res.string.calium_calendar_error_message),
                    actionLabel = stringResource(Res.string.action_retry),
                    onActionClick = CaliumCalendarRepository::retry,
                )
            }

            CaliumCalendarStatus.READY -> {
                val days = uiState.days
                if (days.isEmpty()) {
                    CaliumCalendarStatusBox(modifier = Modifier.weight(1f)) {
                        HomeEmptyStateCard(
                            modifier = Modifier.fillMaxWidth(),
                            title = stringResource(Res.string.calium_calendar_empty_title),
                            message = stringResource(Res.string.calium_calendar_empty_message),
                        )
                    }
                } else {
                    val todayIsoDate = remember {
                        EpisodeReleaseDatePlatform.localIsoDateAtEpochMs(
                            EpisodeReleaseDatePlatform.nowEpochMs(),
                        )
                    }.orEmpty()
                    val initialIndex = remember(days, todayIsoDate) {
                        findInitialCalendarDayIndex(days, todayIsoDate)
                    }
                    var selectedIndex by rememberSaveable(days) {
                        mutableStateOf(initialIndex)
                    }
                    val safeSelectedIndex = selectedIndex.coerceIn(0, days.lastIndex)

                    CaliumCalendarDaySelector(
                        days = days,
                        selectedIndex = safeSelectedIndex,
                        todayIsoDate = todayIsoDate,
                        onSelect = { selectedIndex = it },
                        modifier = Modifier.padding(
                            horizontal = tokens.spacing.screenHorizontal,
                        ),
                    )

                    CaliumCalendarDayContent(
                        day = days[safeSelectedIndex],
                        onOpenDetail = onOpenDetail,
                        listState = listState,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CaliumCalendarStatusBox(
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = tokens.spacing.screenHorizontal,
                end = tokens.spacing.screenHorizontal,
                bottom = nuvioSafeBottomPadding(tokens.spacing.screenBottom),
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * Horizontally scrollable day strip. The initial day is centered with the same
 * clamp rules as the Flutter tab bar in Calium mobile; later selections animate
 * to the center with Nuvio's standard motion tokens.
 */
@Composable
private fun CaliumCalendarDaySelector(
    days: List<CaliumCalendarDay>,
    selectedIndex: Int,
    todayIsoDate: String,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val scrollState = rememberScrollState()
    val layoutDirection = LocalLayoutDirection.current
    val chipCenters = remember(days) { mutableStateMapOf<Int, Float>() }
    var hasPositioned by remember(days) { mutableStateOf(false) }

    LaunchedEffect(
        days,
        selectedIndex,
        scrollState.viewportSize,
        scrollState.maxValue,
        layoutDirection,
    ) {
        if (days.isEmpty()) return@LaunchedEffect
        val centerX = snapshotFlow { chipCenters[selectedIndex] }
            .filterNotNull()
            .first()
        val viewport = scrollState.viewportSize
        if (viewport <= 0) return@LaunchedEffect

        val targetPx = calendarDaySelectorTargetOffset(
            chipCenterPx = centerX,
            viewportPx = viewport,
            maxScrollPx = scrollState.maxValue,
            isRtl = layoutDirection == LayoutDirection.Rtl,
        )

        if (!hasPositioned) {
            scrollState.scrollTo(targetPx)
            hasPositioned = true
        } else if (scrollState.value != targetPx) {
            scrollState.animateScrollTo(
                value = targetPx,
                animationSpec = tween(
                    durationMillis = NuvioTokens.Motion.normalMillis,
                    easing = NuvioTokens.Motion.standard,
                ),
            )
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
    ) {
        days.forEachIndexed { index, day ->
            Chip(
                label = dayChipLabel(day, todayIsoDate),
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                modifier = Modifier.onGloballyPositioned { coordinates ->
                    chipCenters[index] = coordinates.positionInParent().x +
                        coordinates.size.width / 2f
                },
            )
        }
    }
}

@Composable
private fun dayChipLabel(day: CaliumCalendarDay, todayIsoDate: String): String {
    val relativeText = when (calendarRelativeDay(day, todayIsoDate)) {
        CaliumCalendarRelativeDay.TODAY -> stringResource(Res.string.calium_calendar_today)
        CaliumCalendarRelativeDay.TOMORROW -> stringResource(Res.string.calium_calendar_tomorrow)
        CaliumCalendarRelativeDay.YESTERDAY -> stringResource(Res.string.calium_calendar_yesterday)
        null -> null
    }
    val title = day.title.trim()
    val weekday = day.dayName?.trim().orEmpty()
    return when {
        relativeText != null && title.isNotEmpty() -> "$relativeText ($title)"
        relativeText != null -> relativeText
        title.isNotEmpty() && weekday.isNotEmpty() -> "$title $weekday"
        title.isNotEmpty() -> title
        weekday.isNotEmpty() -> weekday
        else -> day.id
    }
}

@Composable
private fun CaliumCalendarDayContent(
    day: CaliumCalendarDay,
    onOpenDetail: (MetaPreview) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    LaunchedEffect(day.id) {
        // Mobile gives every day tab its own list starting at the top.
        listState.scrollToItem(0)
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(
            start = tokens.spacing.screenHorizontal,
            top = tokens.spacing.listGap,
            end = tokens.spacing.screenHorizontal,
            bottom = nuvioSafeBottomPadding(tokens.spacing.screenBottom),
        ).withVerticalBar(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.listGap),
    ) {
        item(key = "calium_calendar_day_${day.id}") {
            CaliumCalendarDaySection(
                day = day,
                onOpenDetail = onOpenDetail,
            )
        }
    }
}

@Composable
private fun CaliumCalendarDaySection(
    day: CaliumCalendarDay,
    onOpenDetail: (MetaPreview) -> Unit,
) {
    NuvioShelfSection(
        title = day.dayName?.takeIf { it.isNotBlank() } ?: day.title,
        entries = day.items,
        key = CaliumCalendarItem::id,
        itemSpacing = 10.dp,
    ) { item ->
        NuvioPosterCard(
            title = item.title,
            imageUrl = item.poster,
            fallbackImageUrl = item.banner,
            detailLine = item.calendarDetailLine(),
            onClick = { onOpenDetail(item.toMetaPreview()) },
        )
    }
}

/** Stable detail route payload for a calendar row. */
fun CaliumCalendarItem.toMetaPreview(): MetaPreview = MetaPreview(
    id = CaliumContentIds.contentId(animeId),
    type = if (contentType.equals("movie", ignoreCase = true)) "movie" else "series",
    name = title,
    poster = poster,
    banner = banner,
    logo = logo,
    posterShape = PosterShape.Poster,
    releaseInfo = releaseDate,
    rawReleaseDate = releaseDate,
    status = if (isOnAir) "Airing" else null,
)

private fun CaliumCalendarItem.calendarDetailLine(): String? {
    val parts = buildList {
        releaseDate?.let { add(formatReleaseDateWithoutYear(it)) }
        val episodeCode = buildString {
            season?.let { append("S$it") }
            episode?.let {
                if (isNotEmpty()) append(' ')
                append("E$it")
            }
        }
        if (episodeCode.isNotEmpty()) add(episodeCode)
    }
    return parts.joinToString(" · ").takeIf { it.isNotEmpty() }
}
