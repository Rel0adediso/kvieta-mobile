package com.kvieta.companion.usage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.kvieta.companion.R
import com.kvieta.companion.ui.KvietaMetricSurface
import com.kvieta.companion.ui.KvietaPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun UsageTimeSummary(date: LocalDate, today: LocalDate, total: Long?, target: Int,
    action: (() -> Unit)?, actionLabel: Int = R.string.usage_chart_edit_goal, onTodayHome: Boolean = false,
    previousTotal: Long? = null, applications: Map<String, Long> = emptyMap()) {
    val colors = MaterialTheme.colorScheme
    val compact = LocalConfiguration.current.screenWidthDp < 480
    KvietaMetricSurface(colors.primaryContainer, padding = if (compact) 14.dp else 18.dp,
        spacing = if (compact) 4.dp else 10.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(if (onTodayHome) R.string.usage_screen_today else R.string.usage_chart_screen_time),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant)
            }
            if (action != null) {
                TextButton(onClick = action, shape = MaterialTheme.shapes.medium) { Text(stringResource(actionLabel)) }
            }
        }
        val fontScale = LocalDensity.current.fontScale
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val showDonut = applications.isNotEmpty() && maxWidth >= 273.dp && fontScale <= 1.35f
            val metricSize = when {
                compact && showDonut && maxWidth < 320.dp -> 34.sp
                compact -> 37.sp
                else -> 44.sp
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(total?.let { duration(it) } ?: "—",
                        modifier = if (total != null) Modifier else Modifier.clearAndSetSemantics {},
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = metricSize, lineHeight = metricSize * 1.16f,
                            fontWeight = FontWeight.SemiBold, letterSpacing = (-1.6).sp, fontFeatureSettings = "tnum"))
                    if (!onTodayHome) Text(if (date == today) stringResource(R.string.personal_today) else date.format(
                        DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                }
                if (showDonut) UsageDonut(applications, compact)
            }
        }
        if (total == null) {
            Text(stringResource(R.string.usage_chart_empty_day), style = MaterialTheme.typography.bodyMedium)
        } else if (target > 0) {
            val targetMillis = target * 60_000L
            val difference = targetMillis - total
            LinearProgressIndicator(progress = { (total.toFloat() / targetMillis).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = if (difference < 0) colors.error else colors.primary,
                trackColor = colors.onSurface.copy(alpha = 0.13f), gapSize = 0.dp, drawStopIndicator = {})
            val status = when {
                difference < 0 -> stringResource(R.string.usage_chart_over_goal, duration(-difference))
                difference == 0L -> stringResource(R.string.usage_chart_goal_met)
                else -> stringResource(R.string.usage_chart_time_left, duration(difference))
            }
            Text(stringResource(R.string.usage_chart_goal_summary, duration(targetMillis), status),
                style = MaterialTheme.typography.bodyMedium)
        }
        if (previousTotal != null) Text(stringResource(R.string.usage_chart_previous_total, duration(previousTotal)),
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun UsageDonut(applications: Map<String, Long>, compact: Boolean) {
    val colors = MaterialTheme.colorScheme
    val segments = remember(applications) {
        val ranked = applications.values.filter { it > 0L }.sortedDescending()
        ranked.take(4) + listOfNotNull(ranked.drop(4).sum().takeIf { it > 0L })
    }
    val total = segments.sum()
    if (total <= 0L) return
    val accents = listOf(colors.primary, colors.secondary, colors.tertiary, colors.primary.copy(alpha = 0.45f),
        colors.outline.copy(alpha = 0.65f))
    val label = pluralStringResource(R.plurals.usage_chart_app_count, applications.size, applications.size)
    Box(Modifier.size(if (compact) 54.dp else 62.dp).clearAndSetSemantics { contentDescription = label },
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = (if (compact) 5.dp else 6.dp).toPx()
            val origin = Offset(stroke / 2f, stroke / 2f)
            val bounds = Size(size.width - stroke, size.height - stroke)
            drawArc(colors.outlineVariant, 0f, 360f, false, origin, bounds, style = Stroke(stroke))
            var start = -90f
            for ((index, amount) in segments.withIndex()) {
                val angle = amount.toDouble().div(total).times(360.0).toFloat()
                val gap = if (segments.size > 1) minOf(4f, angle * 0.30f) else 0f
                drawArc(accents[index], start + gap / 2f, angle - gap, false, origin, bounds, style = Stroke(stroke))
                start += angle
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(applications.size.toString(), style = MaterialTheme.typography.titleMedium, color = colors.primary)
            Text(stringResource(R.string.usage_chart_app_count_caption), style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 8.sp else 9.sp, lineHeight = 10.sp, letterSpacing = 0.sp),
                color = colors.onSurfaceVariant, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UsageTrend(
    results: Map<LocalDate, PhoneUsageDay>,
    today: LocalDate,
    selectedDay: LocalDate,
    window: Int,
    onWindow: (Int) -> Unit,
    onDay: (LocalDate) -> Unit,
) {
    val start = today.minusDays(window - 1L)
    val values = remember(results, start, window) {
        List(window) { index -> results[start.plusDays(index.toLong())]?.screenMillis }
    }
    val maximum = values.filterNotNull().maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val colors = MaterialTheme.colorScheme
    val scale = colors.onSurfaceVariant.copy(alpha = 0.16f)
    val selectedIndex = (selectedDay.toEpochDay() - start.toEpochDay()).toInt()
    val shortDate = DateTimeFormatter.ofPattern("d MMM")
    val previousLabel = stringResource(R.string.usage_chart_previous)
    val nextLabel = stringResource(R.string.usage_chart_next)
    val chartSummary = stringResource(R.string.usage_chart_coverage, values.count { it != null }, window)
    val compact = LocalConfiguration.current.screenWidthDp < 480
    KvietaPanel(padding = if (compact) 14.dp else 18.dp, spacing = if (compact) 3.dp else 6.dp) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.usage_chart_recent), style = if (compact) MaterialTheme.typography.titleMedium
                else MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(end = 8.dp).semantics { heading() })
            UsageRangeSelector(window, onWindow)
        }
        Canvas(
            Modifier.fillMaxWidth().height(if (compact) 65.dp else 84.dp)
                .semantics { contentDescription = chartSummary }
                .pointerInput(start, window, onDay) {
                    detectTapGestures { point ->
                        val index = (point.x / size.width * window).toInt().coerceIn(0, window - 1)
                        onDay(start.plusDays(index.toLong()))
                    }
                }
        ) {
            val stride = size.width / window
            val width = (stride * if (window == 7) 0.56f else 0.65f).coerceAtMost(30.dp.toPx())
            val floor = size.height - 4.dp.toPx()
            for (step in 1..2) {
                val y = floor * step / 3f
                drawLine(scale.copy(alpha = 0.13f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            drawLine(scale, Offset(0f, floor), Offset(size.width, floor), strokeWidth = 1.dp.toPx())
            for ((index, value) in values.withIndex()) {
                val x = stride * (index + 0.5f) - width * 0.5f
                val height = if (value == null) 3.dp.toPx() else
                    ((value.toDouble() / maximum * (floor - 3.dp.toPx())).toFloat()).coerceAtLeast(5.dp.toPx())
                val color = when {
                    index == selectedIndex -> colors.primary
                    value == null -> scale
                    else -> colors.primary.copy(alpha = 0.52f)
                }
                drawRoundRect(color, Offset(x, floor - height), Size(width, height),
                    CornerRadius(minOf(width / 2f, 3.dp.toPx())))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(start.format(shortDate), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text(today.format(shortDate), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onDay(selectedDay.minusDays(1)) }, enabled = selectedDay > start) {
                Text("‹", modifier = Modifier.semantics { contentDescription = previousLabel },
                    style = MaterialTheme.typography.headlineMedium)
            }
            val date = selectedDay.format(shortDate)
            val amount = values.getOrNull(selectedIndex)?.let { duration(it) }
            Text(if (amount != null) stringResource(R.string.usage_chart_selection, date, amount) else date,
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconButton(onClick = { onDay(selectedDay.plusDays(1)) }, enabled = selectedDay < today) {
                Text("›", modifier = Modifier.semantics { contentDescription = nextLabel },
                    style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
}

@Composable
private fun UsageRangeSelector(window: Int, onWindow: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Box {
        Surface(Modifier.matchParentSize().padding(vertical = 5.dp), shape = shape,
            color = colors.surfaceContainerHigh, border = BorderStroke(1.dp, colors.outlineVariant)) {}
        Row(Modifier.padding(horizontal = 3.dp).selectableGroup()) {
            for (amount in listOf(7, 30)) {
                val selected = window == amount
                Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(shape)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onWindow(amount) }),
                    contentAlignment = Alignment.Center) {
                    Surface(shape = shape, color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
                        contentColor = if (selected) colors.onSurface else colors.onSurfaceVariant) {
                        Text(stringResource(R.string.usage_number_of_days, amount),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun UsageAppList(
    day: PhoneUsageDay?,
    apps: Map<String, LaunchableApp>,
    goals: Map<String, Int>,
    onGoals: () -> Unit,
    onOpen: (LaunchableApp) -> Unit,
) {
    val entries = remember(day) { day?.applications.orEmpty().entries.sortedByDescending { it.value } }
    val categories = remember(entries, apps) {
        entries.groupBy { apps[it.key]?.category ?: R.string.personal_app_category_other }
    }
    var category by rememberSaveable(day?.day?.toString()) { mutableIntStateOf(0) }
    var visibleCount by rememberSaveable(day?.day?.toString(), category) { mutableIntStateOf(6) }
    var categoryMenu by remember { mutableStateOf(false) }
    val activeCategory = category.takeIf { it in categories } ?: 0
    val filtered = if (activeCategory == 0) entries else categories[activeCategory].orEmpty()
    val compact = LocalConfiguration.current.screenWidthDp < 480
    val activeLabel = if (activeCategory == 0) stringResource(R.string.usage_chart_all)
        else stringResource(activeCategory, duration(filtered.sumOf { it.value }))
    KvietaPanel(padding = if (compact) 14.dp else 18.dp, spacing = if (compact) 2.dp else 6.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                Text(stringResource(R.string.usage_chart_apps), style = if (compact) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                if (activeCategory != 0) Text(activeLabel, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (categories.size > 1) Box {
                IconButton(onClick = { categoryMenu = true }, colors = IconButtonDefaults.iconButtonColors(
                    contentColor = if (activeCategory == 0) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary)) {
                    Icon(painterResource(R.drawable.ic_filter), contentDescription = stringResource(R.string.usage_chart_category, activeLabel),
                        modifier = Modifier.size(19.dp))
                }
                DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.usage_chart_all)) }, onClick = {
                        category = 0
                        categoryMenu = false
                    })
                    for ((resource, items) in categories) DropdownMenuItem(
                        text = { Text(stringResource(resource, duration(items.sumOf { it.value }))) },
                        onClick = {
                            category = resource
                            categoryMenu = false
                        }
                    )
                }
            }
            TextButton(onClick = onGoals, shape = MaterialTheme.shapes.medium) { Text(stringResource(R.string.usage_chart_goals)) }
        }
        if (entries.isEmpty()) Text(stringResource(R.string.usage_chart_no_apps), style = MaterialTheme.typography.bodyMedium)
        val longest = filtered.firstOrNull()?.value?.coerceAtLeast(1L) ?: 1L
        filtered.take(visibleCount).forEachIndexed { index, (id, millis) ->
            val app = apps[id] ?: LaunchableApp(id, id)
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            key(id) {
                UsageAppRow(app, millis, longest, goals[id], onOpen = { onOpen(app) })
            }
        }
        if (visibleCount < filtered.size) {
            TextButton(onClick = { visibleCount += 8 }) { Text(stringResource(R.string.usage_chart_more_apps)) }
        }
        if (day != null && entries.sumOf { it.value } > day.screenMillis + 60_000L) {
            Text(stringResource(R.string.usage_apps_explanation), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun UsageAppRow(app: LaunchableApp, millis: Long, longest: Long, goal: Int?, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, app.id, context) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(app.id).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(MaterialTheme.shapes.medium)
        .clickable(role = Role.Button, onClick = onOpen).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceVariant, modifier = Modifier.size(32.dp)) {
            val bitmap = icon
            if (bitmap == null) Box(contentAlignment = Alignment.Center) {
                Text(app.label.firstOrNull()?.uppercase() ?: "?", style = MaterialTheme.typography.labelLarge)
            } else Image(bitmap, contentDescription = null, modifier = Modifier.padding(4.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(progress = { (millis.toFloat() / longest).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).clearAndSetSemantics {},
                color = colors.primary.copy(alpha = 0.65f), trackColor = colors.surfaceVariant, gapSize = 0.dp, drawStopIndicator = {})
            if (goal != null) Text(stringResource(R.string.usage_chart_app_goal, goal), style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
        }
        Text(duration(millis), style = MaterialTheme.typography.labelLarge)
    }
}
