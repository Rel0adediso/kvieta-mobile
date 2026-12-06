package com.kvieta.companion.usage

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kvieta.companion.R
import com.kvieta.companion.connection.DesktopSnapshot
import com.kvieta.companion.connection.isStale
import com.kvieta.companion.ui.KvietaPanel
import com.kvieta.companion.ui.KvietaPageAction
import com.kvieta.companion.ui.KvietaPageTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneUsageHome(model: PhoneUsageModel, onEnableNotifications: (() -> Unit)? = null, notificationsEnabled: Boolean,
    computer: DesktopSnapshot? = null, computerProfile: String = "") {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val results = remember(model.days, zone) { model.days.filter { it.zone == zone.id }.associateBy { it.day } }
    val phoneToday = results[today]
    var window by rememberSaveable { mutableIntStateOf(7) }
    var dayText by rememberSaveable(today.toString()) { mutableStateOf(today.toString()) }
    var viewDevices by rememberSaveable { mutableStateOf(false) }
    var options by rememberSaveable { mutableStateOf<UsageOption?>(null) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    var appPicker by rememberSaveable { mutableStateOf<AppPickerAction?>(null) }
    var editingGoal by remember { mutableStateOf<LaunchableApp?>(null) }
    var appSearch by rememberSaveable { mutableStateOf("") }
    var shortcutError by rememberSaveable { mutableStateOf(false) }
    val earliest = today.minusDays(window - 1L)
    val selectedDay = LocalDate.parse(dayText).coerceIn(earliest, today)
    val chosen = results[selectedDay]
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val needApps = appPicker != null || options == UsageOption.AppGoals ||
        chosen?.applications?.isNotEmpty() == true
    val apps by produceState<List<LaunchableApp>?>(null, context, needApps) {
        if (!needApps || value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            try { UsageShortcuts.apps(context) } catch (_: SecurityException) { emptyList() }
        }
    }
    val launchable = remember(apps) { apps.orEmpty().associateBy { it.id } }
    val measuredIds = chosen?.applications.orEmpty().keys
    val unknownIds = remember(measuredIds, model.appGoals, launchable) { (measuredIds + model.appGoals.keys) - launchable.keys }
    val extraApps by produceState<Map<String, LaunchableApp>>(emptyMap(), context, unknownIds) {
        value = withContext(Dispatchers.IO) { UsageShortcuts.labelsFor(context, unknownIds) }
    }
    val reportApps = remember(launchable, extraApps) { launchable + extraApps }
    fun pick(action: AppPickerAction) {
        appSearch = ""
        shortcutError = false
        options = null
        appPicker = action
    }

    KvietaPageTitle(R.string.usage_nav) {
        KvietaPageAction(onClick = { options = UsageOption.Tools }, label = R.string.usage_chart_tools)
    }
    if (computer != null) {
        PrimaryTabRow(selectedTabIndex = if (viewDevices) 1 else 0,
            containerColor = MaterialTheme.colorScheme.background) {
            Tab(selected = !viewDevices, onClick = { viewDevices = false },
                text = { Text(stringResource(R.string.usage_chart_phone)) })
            Tab(selected = viewDevices, onClick = { viewDevices = true },
                text = { Text(stringResource(R.string.usage_chart_devices)) })
        }
    }
    if (model.sampling) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    if (model.failed) Text(stringResource(R.string.usage_error), color = MaterialTheme.colorScheme.error)

    if (viewDevices && computer != null) {
        UsageDeviceReport(model, computer, computerProfile, today, zone, phoneToday)
    } else {
        UsageTimeSummary(selectedDay, today, chosen?.screenMillis,
            if (selectedDay == today) model.dailyTarget(today) else 0, action = if (selectedDay == today) {
                { options = if (model.plan.days.isEmpty()) UsageOption.DailyGoal else UsageOption.WeeklyPlan }
            } else null, applications = chosen?.applications.orEmpty())
        if (!model.allowed && !model.sampling) KvietaPanel {
            Text(stringResource(R.string.usage_chart_permission_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.usage_permission_explanation), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = {
                try { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                catch (_: ActivityNotFoundException) { }
            }) { Text(stringResource(R.string.usage_permission_open)) }
        }
        if (results.isNotEmpty()) {
            UsageTrend(results, today, selectedDay, window, onWindow = { amount ->
                window = amount
                dayText = selectedDay.coerceAtLeast(today.minusDays(amount - 1L)).toString()
            }, onDay = { dayText = it.toString() })
        }
        if (model.allowed || results.isNotEmpty()) {
            UsageAppList(chosen, reportApps, if (selectedDay == today) model.appGoals else emptyMap(),
                onGoals = { options = UsageOption.AppGoals },
                onOpen = { editingGoal = it })
        }
    }
    if (shortcutError) Text(stringResource(R.string.usage_shortcut_unavailable), color = MaterialTheme.colorScheme.error)

    when (options) {
        UsageOption.Tools -> UsageTools(
            sampling = model.sampling,
            remindersEnabled = notificationsEnabled,
            onReminder = onEnableNotifications?.let { enable -> { options = null; enable() } },
            hasHistory = model.days.isNotEmpty(),
            onDismiss = { options = null },
            onTimer = { pick(AppPickerAction.Timer) },
            onShortcut = { pick(AppPickerAction.Shortcut) },
            onGoal = { options = if (model.plan.days.isEmpty()) UsageOption.DailyGoal else UsageOption.WeeklyPlan },
            onAppGoals = { options = UsageOption.AppGoals },
            onRefresh = { options = null; model.refreshIfOpened() },
            onClear = { options = null; clearing = true },
        )
        UsageOption.DailyGoal -> MinuteGoalDialog(R.string.usage_goal, R.string.usage_goal_minutes, model.targetMinutes, 1440,
            onDismiss = { options = null }, onSave = { model.saveGoal(it); options = null })
        UsageOption.WeeklyPlan -> PersonalPlanDialog(model.plan,
            save = { model.savePlan(it); options = null }, dismiss = { options = null })
        UsageOption.AppGoals -> AlertDialog(
            onDismissRequest = { options = null },
            title = { Text(stringResource(R.string.personal_app_goals)) },
            text = {
                val goals = model.appGoals.entries.sortedBy { reportApps[it.key]?.label ?: it.key }
                if (goals.isEmpty()) Text(stringResource(R.string.usage_chart_no_app_goals))
                else LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(goals.size, key = { goals[it].key }) { index ->
                        val (id, minutes) = goals[index]
                        val app = reportApps[id] ?: LaunchableApp(id, id)
                        TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                            options = null
                            editingGoal = app
                        }) {
                            Text(app.label, modifier = Modifier.weight(1f))
                            Text(stringResource(R.string.minutes, minutes))
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { pick(AppPickerAction.Goal) }) {
                Text(stringResource(R.string.personal_add_app_goal))
            } },
            dismissButton = { TextButton(onClick = { options = null }) { Text(stringResource(R.string.link_cancel)) } },
        )
        null -> Unit
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text(stringResource(R.string.usage_history_clear)) },
        confirmButton = { TextButton(onClick = { model.clearHistory(); clearing = false }, enabled = !model.sampling) {
            Text(stringResource(R.string.focus_delete))
        } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text(stringResource(R.string.link_cancel)) } },
    )
    appPicker?.let { action ->
        val choices = remember(apps, appSearch) {
            apps.orEmpty().filter { it.label.contains(appSearch.trim(), ignoreCase = true) }
        }
        AlertDialog(
            onDismissRequest = { appPicker = null },
            title = { Text(stringResource(when (action) {
                AppPickerAction.Timer -> R.string.usage_pick_app
                AppPickerAction.Goal -> R.string.personal_add_app_goal
                AppPickerAction.Shortcut -> R.string.usage_shortcut_add
            })) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = appSearch,
                        onValueChange = { appSearch = it.take(80) },
                        label = { Text(stringResource(R.string.usage_app_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    when {
                        apps == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        apps.orEmpty().isEmpty() -> Text(stringResource(R.string.usage_no_launchable_apps))
                        choices.isEmpty() -> Text(stringResource(R.string.usage_app_no_matches))
                        else -> LazyColumn(modifier = Modifier.weight(1f, fill = false).heightIn(max = 300.dp)) {
                            items(choices.size, key = { choices[it].id }) { index ->
                                val app = choices[index]
                                TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                                    when (action) {
                                        AppPickerAction.Timer -> model.chooseTimedApp(app)
                                        AppPickerAction.Goal -> editingGoal = app
                                        AppPickerAction.Shortcut -> shortcutError = try {
                                            !UsageShortcuts.pin(context, app)
                                        } catch (_: RuntimeException) { true }
                                    }
                                    appPicker = null
                                }) { Text(app.label) }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { appPicker = null }) { Text(stringResource(R.string.link_cancel)) } },
        )
    }
    editingGoal?.let { app ->
        var entry by remember(app.id) { mutableStateOf((model.appGoals[app.id] ?: 30).toString()) }
        val minutes = entry.toIntOrNull()?.takeIf { it in 0..1440 }
        AlertDialog(
            onDismissRequest = { editingGoal = null },
            title = { Text(app.label) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(entry, { entry = it.filter(Char::isDigit).take(4) },
                        label = { Text(stringResource(R.string.usage_goal_minutes)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    val totals = (0L..6L).mapNotNull { offset ->
                        val day = today.minusDays(offset)
                        results[day]?.let { day to (it.applications[app.id] ?: 0L) }
                    }
                    if (totals.isNotEmpty()) {
                        Text(stringResource(R.string.personal_app_week, duration(totals.sumOf { it.second })),
                            style = MaterialTheme.typography.titleSmall)
                        totals.forEach { (day, millis) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(day.format(dateFormat))
                                Text(duration(millis))
                            }
                        }
                    }
                }
            },
            confirmButton = { Button(enabled = minutes != null, onClick = {
                minutes?.let { model.saveAppGoal(app.id, it) }
                editingGoal = null
            }) { Text(stringResource(R.string.usage_goal_save)) } },
            dismissButton = { TextButton(onClick = { editingGoal = null }) { Text(stringResource(R.string.link_cancel)) } },
        )
    }
}

private enum class AppPickerAction { Timer, Goal, Shortcut }
private enum class UsageOption { Tools, DailyGoal, WeeklyPlan, AppGoals }

@Composable
private fun UsageTools(
    sampling: Boolean,
    remindersEnabled: Boolean,
    onReminder: (() -> Unit)?,
    hasHistory: Boolean,
    onDismiss: () -> Unit,
    onTimer: () -> Unit,
    onShortcut: () -> Unit,
    onGoal: () -> Unit,
    onAppGoals: () -> Unit,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.usage_chart_tools)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((label, action) in listOf(
                    R.string.usage_app_timer to onTimer,
                    R.string.usage_shortcut_add to onShortcut,
                    R.string.usage_chart_edit_goal to onGoal,
                    R.string.personal_app_goals to onAppGoals,
                )) {
                    TextButton(onClick = action, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(label), modifier = Modifier.weight(1f))
                    }
                }
                if (!remindersEnabled && onReminder != null) {
                    TextButton(onClick = onReminder, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.usage_enable_reminders), modifier = Modifier.weight(1f))
                    }
                }
                HorizontalDivider()
                TextButton(onClick = onRefresh, enabled = !sampling, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.link_refresh), modifier = Modifier.weight(1f))
                }
                if (hasHistory) TextButton(onClick = onClear, enabled = !sampling, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.usage_history_clear), modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.link_cancel)) } },
    )
}

@Composable
private fun MinuteGoalDialog(title: Int, label: Int, initial: Int, maximum: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var entry by rememberSaveable { mutableStateOf(initial.toString()) }
    val value = entry.toIntOrNull()?.takeIf { it in 0..maximum }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { OutlinedTextField(entry, { entry = it.filter(Char::isDigit).take(4) },
            label = { Text(stringResource(label)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()) },
        confirmButton = { Button(enabled = value != null && value != initial, onClick = { value?.let(onSave) }) {
            Text(stringResource(R.string.usage_goal_save))
        } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.link_cancel)) } },
    )
}

@Composable
private fun UsageDeviceReport(model: PhoneUsageModel, computer: DesktopSnapshot, profile: String,
    today: LocalDate, zone: ZoneId, phone: PhoneUsageDay?) {
    var editingCombined by rememberSaveable { mutableStateOf(false) }
    var editingSplit by rememberSaveable { mutableStateOf(false) }
    val computerMillis = computer.usedSeconds.takeIf { computer.localDay == today.toString() }?.times(1000L)
    val stale = computer.isStale()
    val phoneTimeline = phone?.timeline
    val computerTimeline = computer.activityTimeline
    val measured = remember(phoneTimeline, computerTimeline, stale) {
        if (stale || phoneTimeline == null || computerTimeline == null) null
        else SharedUsageTimeline.combine(phoneTimeline, computerTimeline)
    }
    KvietaPanel {
        Text(stringResource(R.string.usage_device_totals), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        UsageDeviceTotal(stringResource(R.string.usage_phone_label), phone?.screenMillis)
        HorizontalDivider()
        UsageDeviceTotal(computer.deviceName, computerMillis)
        if (stale) Text(stringResource(R.string.link_old_data), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    KvietaPanel {
        Text(stringResource(R.string.usage_chart_device_overlap), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        if (measured != null) {
            val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(zone)
            Text(stringResource(R.string.usage_unique_total, duration(measured.uniqueMillis)), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.usage_common_window, time.format(Instant.ofEpochMilli(measured.start)),
                time.format(Instant.ofEpochMilli(measured.until))), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.usage_overlap_duration, duration(measured.overlapMillis)), style = MaterialTheme.typography.bodyMedium)
        } else Text(stringResource(R.string.usage_timeline_unavailable), style = MaterialTheme.typography.bodyMedium)

        if (phone != null && computerMillis != null && !stale) {
            val combined = phone.screenMillis + computerMillis
            Text(stringResource(R.string.usage_combined_total, duration(combined)), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.usage_device_overlap), style = MaterialTheme.typography.bodySmall)
            val target = model.combinedGoalMinutes
            if (target > 0) {
                LinearProgressIndicator(progress = { (combined / (target * 60_000f)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.usage_combined_progress, duration(combined), target),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        TextButton(onClick = { editingCombined = true }) { Text(stringResource(R.string.usage_chart_combined_goal)) }
    }
    if (editingSplit) {
        DeviceTargetsPanel(model, profile, phone?.screenMillis, computerMillis.takeUnless { stale }, onDismiss = { editingSplit = false })
    } else {
        OutlinedButton(onClick = { editingSplit = true }) { Text(stringResource(R.string.usage_allocated_goals)) }
    }
    if (editingCombined) MinuteGoalDialog(R.string.usage_chart_combined_goal, R.string.usage_combined_goal,
        model.combinedGoalMinutes, 2880, onDismiss = { editingCombined = false },
        onSave = { model.saveCombinedGoal(it); editingCombined = false })
}

@Composable
private fun UsageDeviceTotal(label: String, millis: Long?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(millis?.let { duration(it) } ?: stringResource(R.string.usage_no_data), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun DeviceTargetsPanel(model: PhoneUsageModel, profile: String, phoneMillis: Long?, computerMillis: Long?, onDismiss: () -> Unit) {
    var targets by remember(profile) { mutableStateOf(model.targets(profile)) }
    var phone by rememberSaveable(profile) { mutableStateOf(targets.phoneMinutes.toString()) }
    var computer by rememberSaveable(profile) { mutableStateOf(targets.computerMinutes.toString()) }
    val phoneValue = phone.toIntOrNull()
    val computerValue = computer.toIntOrNull()
    KvietaPanel {
        Text(stringResource(R.string.usage_allocated_goals), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.usage_allocated_explanation))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(phone, { phone = it.filter(Char::isDigit).take(4) }, singleLine = true,
                label = { Text(stringResource(R.string.usage_allocated_phone)) }, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(computer, { computer = it.filter(Char::isDigit).take(4) }, singleLine = true,
                label = { Text(stringResource(R.string.usage_allocated_pc)) }, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Button(enabled = phoneValue != null && phoneValue in 0..1440 && computerValue != null && computerValue in 0..1440,
            onClick = {
                val value = DeviceMinuteTargets(requireNotNull(phoneValue), requireNotNull(computerValue))
                model.saveTargets(profile, value)
                targets = value
            }) { Text(stringResource(R.string.usage_goal_save)) }
        if (targets.phoneMinutes > 0) Text(stringResource(R.string.usage_allocated_phone_remaining,
            phoneMillis?.let { duration((targets.phoneMinutes * 60_000L - it).coerceAtLeast(0)) }
                ?: stringResource(R.string.usage_no_data)))
        if (targets.computerMinutes > 0) Text(stringResource(R.string.usage_allocated_pc_remaining,
            computerMillis?.let { duration((targets.computerMinutes * 60_000L - it).coerceAtLeast(0)) }
                ?: stringResource(R.string.usage_no_data)))
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.link_cancel)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UsageShortcutPrompt(model: PhoneUsageModel, notificationsEnabled: Boolean, onEnableNotifications: (() -> Unit)?) {
    val app = model.shortcut ?: return
    val context = LocalContext.current
    var minutes by rememberSaveable(app.id) { mutableIntStateOf(5) }
    var failed by rememberSaveable(app.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = model::closeShortcut,
        title = { Text(stringResource(R.string.usage_shortcut_heading)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(app.label, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.usage_shortcut_question))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 5, 10, 15, 30).forEach { choice ->
                        FilterChip(selected = choice == minutes, onClick = { minutes = choice },
                            label = { Text(stringResource(if (choice == 0) R.string.usage_shortcut_no_timer
                                else R.string.usage_shortcut_minutes, choice)) })
                    }
                }
                if (minutes > 0 && !notificationsEnabled && onEnableNotifications != null) {
                    TextButton(onClick = onEnableNotifications) { Text(stringResource(R.string.usage_enable_reminders)) }
                }
                if (failed) Text(stringResource(R.string.usage_shortcut_unavailable), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { Button(enabled = minutes == 0 || notificationsEnabled || onEnableNotifications == null, onClick = {
            val opened = try { UsageShortcuts.open(context, app, minutes) }
            catch (_: ActivityNotFoundException) { false }
            if (opened) model.closeShortcut() else failed = true
        }) { Text(stringResource(R.string.usage_shortcut_open)) } },
        dismissButton = { TextButton(onClick = model::closeShortcut) { Text(stringResource(R.string.link_cancel)) } },
    )
}

@Composable
internal fun duration(millis: Long): String {
    val minutes = millis / 60_000
    return if (minutes < 60) stringResource(R.string.usage_duration_minutes, minutes)
        else stringResource(R.string.usage_duration_hours, minutes / 60, minutes % 60)
}
