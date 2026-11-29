package com.nuvio.app.features.caliumcalendar

import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.format.formatReleaseDateWithoutYear
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.SkeletonBlock
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.nuvioTypeScale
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
import nuvio.composeapp.generated.resources.calium_calendar_loading
import nuvio.composeapp.generated.resources.calium_calendar_next_day
import nuvio.composeapp.generated.resources.calium_calendar_on_air
import nuvio.composeapp.generated.resources.calium_calendar_previous_day
import nuvio.composeapp.generated.resources.calium_calendar_release_count
import nuvio.composeapp.generated.resources.calium_calendar_title
import nuvio.composeapp.generated.resources.calium_calendar_today
import nuvio.composeapp.generated.resources.calium_calendar_tomorrow
import nuvio.composeapp.generated.resources.calium_calendar_unavailable_message
import nuvio.composeapp.generated.resources.calium_calendar_unavailable_title
import nuvio.composeapp.generated.resources.calium_calendar_yesterday
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Dedicated Calium release calendar in the native Nuvio browse language.
 *
 * All rows come from the installed Calium content source. There is no add-on
 * fallback and no synthesized schedule. The day selector follows the Calium
 * mobile calendar: it opens on today's row and keeps that row centered in the
 * scrollable day strip. The selected day then owns a summary header with
 * previous/next day navigation and a release list that shows the episode code,
 * clock time and artwork the provider actually supplies.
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
            CaliumCalendarStatus.LOADING -> CaliumCalendarLoadingState(
                modifier = Modifier.weight(1f),
            )

            CaliumCalendarStatus.NOT_AVAILABLE -> CaliumCalendarStatusBox(
                modifier = Modifier.weight(1f),
            ) {
                // The content provider is installed before the first composition
                // (`NuvioApplication.ensureCaliumTransport` -> `setContent`).
                // A retry cannot install it, so this state carries no action.
                HomeEmptyStateCard(
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(Res.string.calium_calendar_unavailable_title),
                    message = stringResource(Res.string.calium_calendar_unavailable_message),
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
                        modifier = Modifier
                            .padding(horizontal = tokens.spacing.screenHorizontal)
                            .padding(top = tokens.spacing.listGap),
                    )

                    CaliumCalendarDayHeader(
                        day = days[safeSelectedIndex],
                        todayIsoDate = todayIsoDate,
                        canGoPrevious = safeSelectedIndex > 0,
                        canGoNext = safeSelectedIndex < days.lastIndex,
                        onPrevious = {
                            calendarDayStepTarget(safeSelectedIndex, -1, days.size)
                                ?.let { selectedIndex = it }
                        },
                        onNext = {
                            calendarDayStepTarget(safeSelectedIndex, 1, days.size)
                                ?.let { selectedIndex = it }
                        },
                        modifier = Modifier.padding(
                            start = tokens.spacing.screenHorizontal,
                            end = tokens.spacing.screenHorizontal,
                            top = tokens.spacing.listGap,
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
private fun CaliumCalendarLoadingState(
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val loadingLabel = stringResource(Res.string.calium_calendar_loading)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = tokens.spacing.screenHorizontal)
            .padding(top = tokens.spacing.listGap)
            .semantics { contentDescription = loadingLabel },
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.listGap),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
        ) {
            repeat(4) {
                SkeletonBlock(
                    modifier = Modifier.weight(1f),
                    height = 36.dp,
                    cornerRadius = NuvioTokens.Radius.md,
                )
            }
        }
        SkeletonBlock(
            modifier = Modifier.fillMaxWidth(),
            height = 92.dp,
            cornerRadius = NuvioTokens.Radius.card,
        )
        repeat(4) {
            SkeletonBlock(
                modifier = Modifier.fillMaxWidth(),
                height = 84.dp,
                cornerRadius = NuvioTokens.Radius.compactCard,
            )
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
    // Prefer the parsed date so the strip follows the app locale; the wire
    // title stays as the fallback for label-only rows.
    val dateText = calendarDayLocalDate(day)
        ?.let(::formatReleaseDateWithoutYear)
        ?.takeIf { it.isNotBlank() }
        ?: day.title.trim().takeIf { it.isNotEmpty() }
        ?: day.dayName?.trim()?.takeIf { it.isNotEmpty() }
        ?: day.id
    return relativeText?.let { "$it ($dateText)" } ?: dateText
}

/**
 * Selected-day summary: localized date, relative marker, release count and
 * previous/next day steps. The strip stays the primary selector; the steps make
 * single-day movement a deliberate, reachable action.
 */
@Composable
private fun CaliumCalendarDayHeader(
    day: CaliumCalendarDay,
    todayIsoDate: String,
    canGoPrevious: Boolean,
    canGoNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val localDate = calendarDayLocalDate(day)
    val relativeLabel = when (calendarRelativeDay(day, todayIsoDate)) {
        CaliumCalendarRelativeDay.TODAY -> stringResource(Res.string.calium_calendar_today)
        CaliumCalendarRelativeDay.TOMORROW -> stringResource(Res.string.calium_calendar_tomorrow)
        CaliumCalendarRelativeDay.YESTERDAY -> stringResource(Res.string.calium_calendar_yesterday)
        null -> null
    }
    val dateLabel = localDate
        ?.let(::formatReleaseDateWithoutYear)
        ?.takeIf { it.isNotBlank() }
        ?: day.title.trim().takeIf { it.isNotEmpty() }
        ?: day.id
    val weekday = remember(localDate, day.dayName) {
        localDate
            ?.let(::caliumCalendarLocalWeekdayLabel)
            ?.takeIf { it.isNotBlank() }
            ?: day.dayName?.trim()?.takeIf { it.isNotEmpty() }
    }
    val eyebrow = relativeLabel ?: weekday
    val countLabel = pluralStringResource(
        Res.plurals.calium_calendar_release_count,
        day.items.size,
        day.items.size,
    )

    NuvioSurfaceCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2),
            ) {
                if (eyebrow != null) {
                    Text(
                        text = eyebrow,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (relativeLabel != null) {
                            tokens.colors.accent
                        } else {
                            tokens.colors.textMuted
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.headlineLarge,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = countLabel,
                        style = MaterialTheme.nuvioTypeScale.bodySm,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                    )
                    if (relativeLabel != null && weekday != null) {
                        Text(
                            text = weekday,
                            style = MaterialTheme.nuvioTypeScale.bodySm,
                            color = tokens.colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            CaliumCalendarDayStepButton(
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = stringResource(Res.string.calium_calendar_previous_day),
                enabled = canGoPrevious,
                onClick = onPrevious,
            )
            CaliumCalendarDayStepButton(
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(Res.string.calium_calendar_next_day),
                enabled = canGoNext,
                onClick = onNext,
            )
        }
    }
}

@Composable
private fun CaliumCalendarDayStepButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = tokens.shapes.avatar,
        color = tokens.colors.surfaceCard,
        contentColor = if (enabled) tokens.colors.textPrimary else tokens.colors.textDisabled,
        border = BorderStroke(tokens.borders.hairline, tokens.colors.borderSubtle),
    ) {
        Box(
            modifier = Modifier.size(NuvioTokens.Space.s40),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(tokens.icons.md),
            )
        }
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
    val sectionDate = calendarDayLocalDate(day)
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
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
    ) {
        itemsIndexed(
            items = day.items,
            key = { index, item -> "calium_calendar_${day.id}_${index}_${item.id}" },
        ) { _, item ->
            CaliumCalendarReleaseRow(
                item = item,
                sectionDate = sectionDate,
                onClick = { onOpenDetail(item.toMetaPreview()) },
            )
        }
    }
}

@Composable
private fun CaliumCalendarReleaseRow(
    item: CaliumCalendarItem,
    sectionDate: String?,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val episodeCode = calendarEpisodeCode(item.season, item.episode)
    val clockLabel = calendarReleaseClockLabel(
        hasClockTime = item.releaseHasClockTime,
        epochMs = item.releaseEpochMs,
    )
    val ownDateLabel = item.releaseDate
        ?.takeIf { calendarRowShowsOwnDate(sectionDate, it) }
        ?.let(::formatReleaseDateWithoutYear)
        ?.takeIf { it.isNotBlank() }
    val timingLabel = listOfNotNull(ownDateLabel, clockLabel).joinToString(" · ")

    Surface(
        onClick = onClick,
        shape = tokens.shapes.compactCard,
        color = tokens.colors.surface,
        border = BorderStroke(tokens.borders.hairline, tokens.colors.borderSubtle),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(NuvioTokens.Space.s10)
                .semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CaliumCalendarReleaseArtwork(
                item = item,
                episodeCode = episodeCode,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (timingLabel.isNotEmpty() || item.isOnAir) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (timingLabel.isNotEmpty()) {
                            Text(
                                text = timingLabel,
                                style = MaterialTheme.nuvioTypeScale.labelSm,
                                color = tokens.colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (item.isOnAir) {
                            Box(
                                modifier = Modifier
                                    .size(NuvioTokens.Space.s6)
                                    .background(tokens.colors.success, CircleShape),
                            )
                            Text(
                                text = stringResource(Res.string.calium_calendar_on_air),
                                style = MaterialTheme.nuvioTypeScale.labelSm,
                                color = tokens.colors.success,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = tokens.colors.textMuted,
                modifier = Modifier.size(tokens.icons.md),
            )
        }
    }
}

@Composable
private fun CaliumCalendarReleaseArtwork(
    item: CaliumCalendarItem,
    episodeCode: String?,
) {
    val tokens = MaterialTheme.nuvio
    val artworkUrl = item.banner?.takeIf { it.isNotBlank() }
        ?: item.poster?.takeIf { it.isNotBlank() }

    Box(
        modifier = Modifier
            .width(108.dp)
            .aspectRatio(16f / 9f)
            .clip(tokens.shapes.poster)
            .background(tokens.colors.surfaceCard),
        contentAlignment = Alignment.Center,
    ) {
        if (artworkUrl != null) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
        if (episodeCode != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(NuvioTokens.Space.s6)
                    .clip(tokens.shapes.chip)
                    .background(tokens.colors.overlayScrim)
                    .padding(
                        horizontal = NuvioTokens.Space.s6,
                        vertical = NuvioTokens.Space.s2,
                    ),
            ) {
                Text(
                    text = episodeCode,
                    style = MaterialTheme.nuvioTypeScale.labelXs,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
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
