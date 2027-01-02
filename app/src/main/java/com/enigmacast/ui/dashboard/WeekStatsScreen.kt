package com.enigmacast.ui.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.enigmacast.R
import com.enigmacast.domain.diary.DayPart
import com.enigmacast.domain.diary.OftenChannel
import com.enigmacast.domain.diary.WeekSource
import com.enigmacast.domain.diary.WeekStats
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.EnigmaType
import com.enigmacast.ui.theme.TvButton
import com.enigmacast.ui.theme.trackedFocusRequester
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Vivid accent palette for the weekly page; readable on every skin's dark background. */
private object WeekPalette {
    val Cyan = Color(0xFF24D9FF)
    val Violet = Color(0xFF9B7BFF)
    val Pink = Color(0xFFFF6FB5)
    val Amber = Color(0xFFFFC247)
    val Green = Color(0xFF3DDC97)
    val Orange = Color(0xFFFF8A4C)
    val Blue = Color(0xFF5B8DEF)
    val Bars = listOf(Cyan, Violet, Pink, Amber, Green)
    val Parts = listOf(Blue, Amber, Orange, Violet)
}

private val CardShape = RoundedCornerShape(16.dp)

@Composable
private fun durationText(seconds: Long): String {
    val minutes = seconds / 60
    return if (minutes < 60) {
        stringResource(R.string.week_stats_minutes, minutes.toInt())
    } else {
        stringResource(R.string.week_stats_hours, String.format(Locale.getDefault(), "%.1f", seconds / 3600.0))
    }
}

private fun dayLabel(dayEpochSec: Long, pattern: String): String =
    Instant.ofEpochSecond(dayEpochSec).atZone(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))

private fun weekdayShort(dayEpochSec: Long): String =
    Instant.ofEpochSecond(dayEpochSec).atZone(ZoneOffset.UTC).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())

/**
 * The colourful weekly viewing page, opened from the button in My Items.
 * Back (or Escape) closes it and returns to My Items.
 */
@Composable
fun WeekStatsScreen(
    stats: WeekStats,
    often: List<OftenChannel>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val scroll = rememberScrollState()
    val pageFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { pageFocus.requestFocus() } }
    // Predictive back (Android 13+); older TVs send Back as a key, handled below.
    BackHandler { onClose() }

    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF0B1026), Color(0xFF151238), Color(0xFF0A1A2E)),
                ),
            )
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Back || e.key == Key.Escape) {
                    if (e.type == KeyEventType.KeyUp) onClose()
                    true
                } else {
                    false
                }
            }
            .focusRequester(pageFocus)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> { scroll.dispatchRawDelta(160f); true }
                    Key.DirectionUp -> { scroll.dispatchRawDelta(-160f); true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(horizontal = 36.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Header(stats)
            if (!stats.hasAnything) {
                EmptyState()
            } else {
                // Top lists first, so they are on screen without scrolling on 1080p.
                Row(Modifier.fillMaxWidth().height(262.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Card(stringResource(R.string.week_stats_top_series), WeekPalette.Violet, Modifier.weight(1f).fillMaxHeight()) {
                        TopTitles(stats.topSeries, WeekPalette.Violet, series = true, progress.value)
                    }
                    Card(stringResource(R.string.week_stats_top_films), WeekPalette.Pink, Modifier.weight(1f).fillMaxHeight()) {
                        TopTitles(stats.topFilms, WeekPalette.Pink, series = false, progress.value)
                    }
                    Card(stringResource(R.string.week_stats_top), WeekPalette.Amber, Modifier.weight(1f).fillMaxHeight()) {
                        TopChannels(stats, progress.value)
                    }
                }
                KpiRow(stats, progress.value)
                Row(Modifier.fillMaxWidth().height(236.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Card(stringResource(R.string.week_stats_per_day), WeekPalette.Cyan, Modifier.weight(1.5f).fillMaxHeight()) {
                        DayBars(stats, progress.value)
                    }
                    Card(stringResource(R.string.week_stats_mix), WeekPalette.Green, Modifier.weight(1f).fillMaxHeight()) {
                        MixDonut(stats, progress.value)
                    }
                }
                Row(Modifier.fillMaxWidth().height(210.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Card(stringResource(R.string.week_stats_sources), WeekPalette.Blue, Modifier.weight(1f).fillMaxHeight()) {
                        SourceDonut(stats, progress.value)
                    }
                    Card(
                        stringResource(if (stats.hasDayParts) R.string.week_stats_daypart else R.string.often_now_title),
                        WeekPalette.Orange,
                        Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        if (stats.hasDayParts) DayParts(stats, progress.value) else OftenList(often)
                    }
                    if (stats.hasDayParts && often.isNotEmpty()) {
                        Card(stringResource(R.string.often_now_title), WeekPalette.Violet, Modifier.weight(1f).fillMaxHeight()) {
                            OftenList(often)
                        }
                    }
                }
                if (stats.approximated) {
                    Text(stringResource(R.string.week_stats_approx), color = Color(0xFFB8C0E0), fontSize = 13.sp)
                }
            }
            Text(
                stringResource(R.string.week_stats_back),
                color = Color(0xFFB8C0E0),
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Header(stats: WeekStats) {
    val first = stats.days.first().dayEpochSec
    val last = stats.days.last().dayEpochSec
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(WeekPalette.Violet, WeekPalette.Pink))),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(26.dp)) {
                val w = size.width / 5f
                val hs = listOf(0.45f, 0.8f, 0.6f, 1f)
                hs.forEachIndexed { i, h ->
                    drawRoundRect(
                        Color.White,
                        topLeft = Offset(i * (w + w / 3f) + w / 6f, size.height * (1f - h)),
                        size = Size(w, size.height * h),
                        cornerRadius = CornerRadius(w / 3f),
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.week_stats_title), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.week_stats_subtitle),
                color = Color(0xFFB8C0E0),
                fontSize = 14.sp,
            )
        }
        Text(
            dayLabel(first, "d MMM") + " – " + dayLabel(last, "d MMM"),
            color = WeekPalette.Cyan,
            fontSize = 18.sp,
            fontWeight = EnigmaType.Strong,
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(WeekPalette.Cyan.copy(alpha = 0.14f))
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun Card(title: String, accent: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .clip(CardShape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, accent.copy(alpha = 0.35f), CardShape)
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(accent))
            Spacer(Modifier.width(8.dp))
            Text(title, color = accent, fontSize = 16.sp, fontWeight = EnigmaType.Strong)
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun KpiRow(stats: WeekStats, p: Float) {
    Row(Modifier.fillMaxWidth().height(124.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Kpi(
            stringResource(R.string.week_stats_this_week),
            durationText((stats.thisWeekSeconds * p).toLong()),
            WeekPalette.Cyan,
            compareText(stats),
            Modifier.weight(1.2f),
        )
        Kpi(stringResource(R.string.week_stats_last_week), durationText((stats.lastWeekSeconds * p).toLong()), WeekPalette.Violet, null, Modifier.weight(1f))
        Kpi(
            stringResource(R.string.week_stats_busiest),
            stats.busiestDayEpochSec?.let { weekdayShort(it) } ?: "–",
            WeekPalette.Pink,
            stats.busiestDayEpochSec?.let { durationText(stats.busiestDaySeconds) },
            Modifier.weight(1f),
        )
        Kpi(
            stringResource(R.string.week_stats_streak),
            if (stats.streakDays == 1) stringResource(R.string.week_stats_streak_one) else stringResource(R.string.week_stats_streak_days, stats.streakDays),
            WeekPalette.Amber,
            stringResource(R.string.week_stats_active_days, stats.activeDays),
            Modifier.weight(1f),
        )
        Kpi(stringResource(R.string.week_stats_channels), stats.distinctChannels.toString(), WeekPalette.Green, null, Modifier.weight(0.8f))
    }
}

@Composable
private fun compareText(stats: WeekStats): String? {
    val change = stats.changePercent ?: return if (stats.thisWeekSeconds > 0) stringResource(R.string.week_stats_vs_none) else null
    val diff = kotlin.math.abs(stats.thisWeekSeconds - stats.lastWeekSeconds)
    return when {
        kotlin.math.abs(change) < 5 -> stringResource(R.string.week_stats_vs_same)
        change > 0 -> stringResource(R.string.week_stats_vs_more, durationText(diff))
        else -> stringResource(R.string.week_stats_vs_less, durationText(diff))
    }
}

@Composable
private fun Kpi(label: String, value: String, accent: Color, sub: String?, modifier: Modifier) {
    Column(
        modifier
            .fillMaxHeight()
            .clip(CardShape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.28f), accent.copy(alpha = 0.08f))))
            .border(1.dp, accent.copy(alpha = 0.45f), CardShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, color = accent, fontSize = 14.sp, fontWeight = EnigmaType.Strong, maxLines = 1)
        Text(value, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
        if (sub != null) Text(sub, color = Color(0xFFD0D6F0), fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DayBars(stats: WeekStats, p: Float) {
    val max = (stats.days.maxOfOrNull { it.seconds } ?: 0L).coerceAtLeast(60L)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        stats.days.forEachIndexed { i, d ->
            val color = if (d.today) WeekPalette.Amber else WeekPalette.Bars[i % WeekPalette.Bars.size]
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (d.seconds > 0) durationText(d.seconds) else "",
                    color = Color(0xFFD0D6F0),
                    fontSize = 11.sp,
                    maxLines = 1,
                )
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width * 0.62f
                        val x = (size.width - w) / 2f
                        drawRoundRect(
                            Color.White.copy(alpha = 0.06f),
                            topLeft = Offset(x, 0f),
                            size = Size(w, size.height),
                            cornerRadius = CornerRadius(w / 4f),
                        )
                        val h = size.height * (d.seconds.toFloat() / max) * p
                        if (h > 0f) {
                            drawRoundRect(
                                Brush.verticalGradient(listOf(color, color.copy(alpha = 0.55f)), startY = size.height - h, endY = size.height),
                                topLeft = Offset(x, size.height - h),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(w / 4f),
                            )
                        }
                    }
                }
                Text(
                    if (d.today) stringResource(R.string.week_stats_today) else weekdayShort(d.dayEpochSec),
                    color = if (d.today) WeekPalette.Amber else Color.White,
                    fontSize = 13.sp,
                    fontWeight = EnigmaType.Strong,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    // "Vandaag"/"Today" is wider than its bar column: let it use the gaps beside it.
                    modifier = Modifier.wrapContentWidth(unbounded = true),
                )
            }
        }
    }
}

@Composable
private fun SourceDonut(stats: WeekStats, p: Float) {
    val total = stats.satelliteSeconds + stats.iptvSeconds
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.fillMaxHeight().weight(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                val stroke = size.minDimension * 0.16f
                val d = size.minDimension - stroke
                val topLeft = Offset((size.width - d) / 2f, (size.height - d) / 2f)
                drawArc(Color.White.copy(alpha = 0.08f), 0f, 360f, false, topLeft, Size(d, d), style = Stroke(stroke))
                if (total > 0) {
                    val satSweep = 360f * stats.satelliteSeconds / total * p
                    val iptvSweep = 360f * stats.iptvSeconds / total * p
                    drawArc(WeekPalette.Cyan, -90f, satSweep, false, topLeft, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Butt))
                    drawArc(WeekPalette.Pink, -90f + satSweep, iptvSweep, false, topLeft, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Butt))
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(durationText(total), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Legend(WeekPalette.Cyan, stringResource(R.string.week_stats_satellite), stats.satelliteSeconds, total)
            Legend(WeekPalette.Pink, stringResource(R.string.week_stats_iptv), stats.iptvSeconds, total)
        }
    }
}

@Composable
private fun MixDonut(stats: WeekStats, p: Float) {
    val live = stats.liveSeconds
    val films = stats.filmSeconds
    val series = stats.seriesSeconds
    val total = live + films + series
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.fillMaxHeight().weight(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                val stroke = size.minDimension * 0.16f
                val d = size.minDimension - stroke
                val topLeft = Offset((size.width - d) / 2f, (size.height - d) / 2f)
                drawArc(Color.White.copy(alpha = 0.08f), 0f, 360f, false, topLeft, Size(d, d), style = Stroke(stroke))
                if (total > 0) {
                    val a = 360f * live / total * p
                    val b = 360f * films / total * p
                    val c = 360f * series / total * p
                    drawArc(WeekPalette.Cyan, -90f, a, false, topLeft, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Butt))
                    drawArc(WeekPalette.Pink, -90f + a, b, false, topLeft, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Butt))
                    drawArc(WeekPalette.Violet, -90f + a + b, c, false, topLeft, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Butt))
                }
            }
            Text(durationText(total), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Legend(WeekPalette.Cyan, stringResource(R.string.week_stats_live), live, total)
            Legend(WeekPalette.Pink, stringResource(R.string.week_stats_films), films, total)
            Legend(WeekPalette.Violet, stringResource(R.string.week_stats_series), series, total)
        }
    }
}

@Composable
private fun TopTitles(list: List<com.enigmacast.domain.diary.VodTitleStat>, accent: Color, series: Boolean, p: Float) {
    if (list.isEmpty()) {
        Text(
            stringResource(if (series) R.string.week_stats_no_series else R.string.week_stats_no_films),
            color = Color(0xFFB8C0E0),
            fontSize = 14.sp,
        )
        return
    }
    val max = list.maxOf { it.seconds }.coerceAtLeast(1L)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        list.forEachIndexed { i, item ->
            val color = WeekPalette.Bars[(i + if (series) 1 else 2) % WeekPalette.Bars.size]
            Row(verticalAlignment = Alignment.CenterVertically) {
                PosterOrInitials(item.poster, item.title, color)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.title,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = EnigmaType.Strong,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(durationText(item.seconds), color = Color(0xFFD0D6F0), fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.weight(1f).height(7.dp)) {
                            drawRoundRect(Color.White.copy(alpha = 0.08f), cornerRadius = CornerRadius(size.height / 2f))
                            val w = size.width * item.seconds.toFloat() / max * p
                            if (w > 0f) drawRoundRect(color, size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2f))
                        }
                        if (series) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (item.episodes == 1) stringResource(R.string.week_stats_episode_one) else stringResource(R.string.week_stats_episodes, item.episodes),
                                color = Color(0xFFB8C0E0),
                                fontSize = 11.sp,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Poster only when it is already in the local image cache; otherwise coloured initials. */
@Composable
private fun PosterOrInitials(poster: String?, title: String, color: Color) {
    var failed by remember(poster) { mutableStateOf(false) }
    Box(
        Modifier.size(width = 26.dp, height = 36.dp).clip(RoundedCornerShape(5.dp)).background(color.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials(title), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        if (!poster.isNullOrBlank() && !failed) {
            val context = androidx.compose.ui.platform.LocalContext.current
            coil3.compose.AsyncImage(
                model = coil3.request.ImageRequest.Builder(context)
                    .data(poster)
                    .networkCachePolicy(coil3.request.CachePolicy.DISABLED)
                    .build(),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun initials(title: String): String =
    title.split(' ', '.', '-', ':').filter { it.isNotBlank() && it[0].isLetterOrDigit() }.take(2)
        .joinToString("") { it[0].uppercaseChar().toString() }.ifBlank { "?" }
@Composable
private fun Legend(color: Color, label: String, seconds: Long, total: Long) {
    val pct = if (total > 0) Math.round(seconds * 100.0 / total).toInt() else 0
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = EnigmaType.Strong)
            Text(durationText(seconds) + "  ·  " + pct + "%", color = Color(0xFFD0D6F0), fontSize = 13.sp)
        }
    }
}

@Composable
private fun TopChannels(stats: WeekStats, p: Float) {
    if (stats.topChannels.isEmpty()) {
        Text(stringResource(R.string.week_stats_no_this_week), color = Color(0xFFB8C0E0), fontSize = 14.sp)
        return
    }
    val max = stats.topChannels.maxOf { it.seconds }.coerceAtLeast(1L)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        stats.topChannels.forEachIndexed { i, ch ->
            val color = WeekPalette.Bars[i % WeekPalette.Bars.size]
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (i + 1).toString(),
                    color = color,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(22.dp),
                )
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(ch.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(
                            durationText(ch.seconds) + "  ·  " + stringResource(if (ch.source == WeekSource.SATELLITE) R.string.week_stats_satellite else R.string.week_stats_iptv),
                            color = Color(0xFFD0D6F0),
                            fontSize = 12.sp,
                        )
                    }
                    Canvas(Modifier.fillMaxWidth().height(8.dp).padding(top = 2.dp)) {
                        drawRoundRect(Color.White.copy(alpha = 0.08f), cornerRadius = CornerRadius(size.height / 2f))
                        val w = size.width * ch.seconds.toFloat() / max * p
                        if (w > 0f) drawRoundRect(Brush.horizontalGradient(listOf(color.copy(alpha = 0.7f), color)), size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DayParts(stats: WeekStats, p: Float) {
    val labels = listOf(
        R.string.week_stats_night,
        R.string.week_stats_morning,
        R.string.week_stats_afternoon,
        R.string.week_stats_evening,
    )
    val max = stats.dayParts.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        stats.dayParts.forEachIndexed { i, s ->
            val color = WeekPalette.Parts[i]
            Column {
                Row {
                    Text(stringResource(labels[i]), color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(durationText(s), color = Color(0xFFD0D6F0), fontSize = 12.sp)
                }
                Canvas(Modifier.fillMaxWidth().height(9.dp).padding(top = 2.dp)) {
                    drawRoundRect(Color.White.copy(alpha = 0.08f), cornerRadius = CornerRadius(size.height / 2f))
                    val w = size.width * s.toFloat() / max * p
                    if (w > 0f) drawRoundRect(color, size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2f))
                }
            }
        }
    }
}

@Composable
private fun OftenList(often: List<OftenChannel>) {
    if (often.isEmpty()) {
        Text(stringResource(R.string.week_stats_often_none), color = Color(0xFFB8C0E0), fontSize = 14.sp)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        often.forEachIndexed { i, ch ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(WeekPalette.Bars[i % WeekPalette.Bars.size]))
                Spacer(Modifier.width(8.dp))
                Text(ch.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxWidth().height(420.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(150.dp)) {
            val colors = WeekPalette.Bars
            val w = size.width / 9f
            for (i in 0 until 5) {
                val h = size.height * (0.25f + 0.12f * i)
                drawRoundRect(
                    colors[i].copy(alpha = 0.55f),
                    topLeft = Offset(i * 2 * w + w / 2f, size.height - h),
                    size = Size(w * 1.3f, h),
                    cornerRadius = CornerRadius(w / 2f),
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(stringResource(R.string.week_stats_empty_title), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.week_stats_empty_body), color = Color(0xFFB8C0E0), fontSize = 16.sp)
    }
}

/** The button in My Items that opens [WeekStatsScreen]: the app's standard compact [TvButton]. */
@Composable
fun WeekStatsButton(
    summarySeconds: Long,
    topName: String?,
    focusRequester: FocusRequester,
    rowsFocusable: Boolean,
    menuFocus: FocusRequester,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvButton(
            text = stringResource(R.string.week_stats_open),
            onClick = onOpen,
            compact = true,
            modifier = Modifier
                .trackedFocusRequester(focusRequester)
                .focusProperties {
                    canFocus = rowsFocusable
                    left = menuFocus
                },
        )
        Spacer(Modifier.width(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            listOf(8.dp, 14.dp, 11.dp, 18.dp).forEachIndexed { i, h ->
                Box(Modifier.width(5.dp).height(h).clip(RoundedCornerShape(2.dp)).background(WeekPalette.Bars[i]))
            }
        }
        Spacer(Modifier.width(10.dp))
        val sub = durationText(summarySeconds) + (topName?.let { "  ·  " + it } ?: "")
        Text(sub, color = EnigmaColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
