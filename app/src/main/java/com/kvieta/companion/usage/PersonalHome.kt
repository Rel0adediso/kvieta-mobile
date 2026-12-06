package com.kvieta.companion.usage

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kvieta.companion.R
import com.kvieta.companion.focus.FocusModel
import com.kvieta.companion.ui.KvietaPanel
import com.kvieta.companion.ui.KvietaPageAction
import com.kvieta.companion.ui.KvietaPageTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun PersonalHome(usage: PhoneUsageModel, focus: FocusModel, openFocus: () -> Unit,
    openUsage: () -> Unit, openSettings: () -> Unit) {
    var editingPlan by rememberSaveable { mutableStateOf(false) }
    val now = LocalDateTime.now()
    val today = now.toLocalDate()
    val zone = ZoneId.systemDefault().id
    val todayUsage = usage.days.firstOrNull { it.day == today && it.zone == zone }
    val yesterday = usage.days.firstOrNull { it.day == today.minusDays(1) && it.zone == zone }
    val focusMinutes = focus.data.history.filter { it.finishedAt.atZone(ZoneId.systemDefault()).toLocalDate() == today }
        .sumOf { it.workMillis } / 60_000
    KvietaPageTitle(R.string.personal_today) {
        KvietaPageAction(onClick = openSettings, label = R.string.personal_options)
    }
    UsageTimeSummary(today, today, todayUsage?.screenMillis, usage.dailyTarget(today), action = openUsage,
        actionLabel = R.string.usage_chart_open_report, onTodayHome = true, previousTotal = yesterday?.screenMillis,
        applications = todayUsage?.applications.orEmpty())
    KvietaPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.focus_heading), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.personal_focus_today, focusMinutes), style = MaterialTheme.typography.bodyMedium)
            }
            Button(onClick = openFocus, modifier = Modifier.widthIn(max = 160.dp), shape = MaterialTheme.shapes.medium) {
                Text(stringResource(if (focus.data.active != null) R.string.personal_open_session else R.string.personal_open_focus))
            }
        }
    }
    KvietaPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.personal_week_plan), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { editingPlan = true }, modifier = Modifier.widthIn(max = 150.dp), shape = MaterialTheme.shapes.medium) {
                Text(stringResource(R.string.personal_edit_week))
            }
        }
        val window = usage.plan.nextWindow(now)
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        if (window == null) Text(stringResource(R.string.personal_plan_empty))
        else Text(stringResource(R.string.personal_plan_summary,
            window.start.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()),
            window.start.format(time), window.end.format(time), window.minutes))
    }
    val rhythm = remember(today, zone, usage.days, focus.data.history, usage.rhythmResetTime) {
        WeeklyRhythm.measure(today, ZoneId.of(zone), usage.days, focus.data.history, usage.rhythmResetTime)
    }
    WeeklyRhythmPanel(rhythm)
    if (editingPlan) PersonalPlanDialog(usage.plan, {
        usage.savePlan(it)
        editingPlan = false
    }, { editingPlan = false })
}

@Composable
private fun WeeklyRhythmPanel(rhythm: WeeklyRhythm) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shareError by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val heading = stringResource(R.string.personal_rhythm)
    val labels by produceState(emptyMap<String, String>(), context, rhythm.appChanges.isNotEmpty()) {
        if (rhythm.appChanges.isNotEmpty()) value = withContext(Dispatchers.IO) {
            runCatching { UsageShortcuts.apps(context).associate { it.id to it.label } }.getOrDefault(emptyMap())
        }
    }
    val summary = stringResource(R.string.personal_rhythm_focus, rhythm.focusMinutes, rhythm.completedSessions)
    val usageSummary = if (rhythm.measuredDays > 0) stringResource(R.string.personal_rhythm_screen, rhythm.screenMinutes,
        rhythm.measuredDays, rhythm.screenMinutes / rhythm.measuredDays) else null
    KvietaPanel {
        Text(stringResource(R.string.personal_rhythm), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        usageSummary?.let { Text(it) }
        rhythm.comparableChangeMinutes?.let { Text(stringResource(R.string.personal_rhythm_change, it)) }
        Text(summary)
        if (rhythm.focusStreak > 0) {
            Text(stringResource(R.string.personal_focus_streak, rhythm.focusStreak))
            Text(stringResource(R.string.personal_rhythm_protectors, rhythm.protectors))
            listOf(3, 7, 14, 30, 50, 100).firstOrNull { it > rhythm.focusStreak }?.let {
                Text(stringResource(R.string.personal_rhythm_milestone, it), style = MaterialTheme.typography.bodySmall)
            }
        }
        rhythm.appChanges.forEach { (pkg, delta) ->
            labels[pkg]?.let { Text(stringResource(R.string.personal_app_trend, it, delta)) }
        }
        if (rhythm.measuredDays > 0 || rhythm.completedSessions > 0) TextButton(enabled = !sharing, onClick = {
            scope.launch {
                sharing = true
                shareError = false
                try {
                    val share = withContext(Dispatchers.IO) { RhythmCardShare.create(context, heading, summary, usageSummary) }
                    context.startActivity(Intent.createChooser(share, null))
                } catch (ex: CancellationException) { throw ex }
                catch (_: Exception) { shareError = true }
                finally { sharing = false }
            }
        }) { Text(stringResource(R.string.personal_share_rhythm)) }
        if (shareError) Text(stringResource(R.string.personal_share_failed), color = MaterialTheme.colorScheme.error)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonalPlanDialog(plan: PersonalUsagePlan, save: (PersonalUsagePlan) -> Unit, dismiss: () -> Unit) {
    var draft by remember(plan) { mutableStateOf(plan.days) }
    var selected by rememberSaveable { mutableStateOf(DayOfWeek.MONDAY) }
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) {
        val day = selected
        PhoneDayDialog(day, draft[day], {
            draft = if (it == null) draft - day else draft + (day to it)
            editing = false
        }, { editing = false })
        return
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.personal_week_plan)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.personal_plan_advisory))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        draft = DayOfWeek.entries.take(5).associateWith { PhoneDayPlan(LocalTime.of(9, 0), LocalTime.of(21, 0), 90) }
                    }) { Text(stringResource(R.string.personal_template_weekdays)) }
                    TextButton(onClick = {
                        draft = DayOfWeek.entries.associateWith { PhoneDayPlan(LocalTime.of(8, 0), LocalTime.of(20, 0), 60) }
                    }) { Text(stringResource(R.string.personal_template_evening)) }
                }
                val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
                for (day in DayOfWeek.entries) {
                    val item = draft[day]
                    TextButton(onClick = { selected = day; editing = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(day.getDisplayName(TextStyle.FULL, Locale.getDefault()), modifier = Modifier.weight(1f))
                        Text(if (item == null) stringResource(R.string.personal_rest_day) else
                            stringResource(R.string.personal_plan_day_value, item.start.format(time), item.end.format(time), item.minutes))
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { save(PersonalUsagePlan(draft)) }) { Text(stringResource(R.string.personal_save_plan)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.link_cancel)) } },
    )
}

@Composable
private fun PhoneDayDialog(day: DayOfWeek, initial: PhoneDayPlan?, apply: (PhoneDayPlan?) -> Unit, dismiss: () -> Unit) {
    var start by rememberSaveable(day) { mutableStateOf(initial?.start?.toString() ?: "09:00") }
    var end by rememberSaveable(day) { mutableStateOf(initial?.end?.toString() ?: "21:00") }
    var minutes by rememberSaveable(day) { mutableStateOf((initial?.minutes ?: 90).toString()) }
    val value = runCatching { PhoneDayPlan(LocalTime.parse(start), LocalTime.parse(end), minutes.toInt()) }.getOrNull()
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(day.getDisplayName(TextStyle.FULL, Locale.getDefault())) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(start, { start = it.take(5) }, label = { Text(stringResource(R.string.personal_plan_start)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(end, { end = it.take(5) }, label = { Text(stringResource(R.string.personal_plan_end)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(minutes, { minutes = it.filter { char -> char in '0'..'9' }.take(4) },
                    label = { Text(stringResource(R.string.personal_plan_minutes)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (value == null) Text(stringResource(R.string.personal_plan_invalid), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { apply(null) }) { Text(stringResource(R.string.personal_rest_day)) }
            }
        },
        confirmButton = { Button(enabled = value != null, onClick = { value?.let(apply) }) {
            Text(stringResource(R.string.personal_plan_apply_day))
        } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.link_cancel)) } },
    )
}
