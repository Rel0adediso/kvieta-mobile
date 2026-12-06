package com.kvieta.companion.focus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kvieta.companion.R
import com.kvieta.companion.connection.ConnectionModel
import com.kvieta.companion.connection.CommandStatus
import com.kvieta.companion.ui.KvietaMetricSurface
import com.kvieta.companion.ui.KvietaPageTitle
import com.kvieta.companion.ui.KvietaPanel
import java.time.ZoneId
import java.time.LocalDate
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FocusHome(model: FocusModel, connection: ConnectionModel? = null) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var routineId by rememberSaveable { mutableStateOf<String?>(null) }
    var visibleHistory by rememberSaveable { mutableIntStateOf(20) }
    var clearHistory by rememberSaveable { mutableStateOf(false) }
    var discardTransfer by rememberSaveable { mutableStateOf(false) }
    val data = model.data
    val active = data.active

    KvietaPageTitle(R.string.focus_heading)
    if (model.loading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        return
    }
    if (model.storageError) Text(stringResource(R.string.focus_storage_error), color = MaterialTheme.colorScheme.error)
    val tabs = listOf(R.string.focus_today, R.string.focus_routines, R.string.focus_history)
    PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
        tabs.forEachIndexed { index, label ->
            Tab(selected = tab == index, onClick = { tab = index }, text = { Text(stringResource(label)) })
        }
    }

    when (tab) {
        0 -> {
            val remaining = connection?.snapshot?.focusRemainingSeconds
            if (remaining != null || connection?.waitingForFocusTransfer == true) KvietaPanel {
                Text(stringResource(R.string.focus_pc_heading), style = MaterialTheme.typography.titleMedium)
                if (remaining != null) Text(displayTime(remaining * 1000), style = MaterialTheme.typography.titleLarge)
                if (connection?.waitingForFocusTransfer == true) {
                    Text(stringResource(if (connection.commandStatus == CommandStatus.UNCONFIRMED)
                        R.string.command_unconfirmed else R.string.focus_handoff_waiting))
                    if (connection.commandStatus == CommandStatus.UNCONFIRMED && data.offeredToDesktop == null)
                        TextButton(onClick = connection::abandonExpiredFocusTransfer) { Text(stringResource(R.string.focus_handoff_abandon)) }
                } else if (active == null && connection?.snapshot?.activeDesktopFocusId != null) {
                    Button(onClick = connection::transferFocusFromDesktop, enabled = connection.canSubmitCommand) {
                        Text(stringResource(R.string.focus_handoff_take))
                    }
                }
            }
            if (data.offeredToDesktop != null) KvietaPanel {
                Text(stringResource(R.string.focus_handoff_phone_paused))
                if (connection?.focusTransferInProgress != true || connection.commandStatus == CommandStatus.UNCONFIRMED) {
                    TextButton(onClick = { discardTransfer = true }) { Text(stringResource(R.string.focus_handoff_abandon)) }
                }
            } else if (active != null) {
                FocusTimer(active, model)
                if (active.phase == FocusPhase.WORK && connection?.canSendFocusToDesktop == true) {
                    TextButton(onClick = {
                        model.prepareTransferToDesktop()?.let { paused ->
                            connection.transferFocusToDesktop(paused.id, paused.workTargetMillis / 1000,
                                (paused.workTargetMillis - paused.remainingMillis) / 1000, paused.title)
                        }
                    }) { Text(stringResource(R.string.focus_handoff_send)) }
                }
            } else if (connection?.focusTransferInProgress != true) {
                val today = LocalDate.now().dayOfWeek.value
                val scheduled = data.routines.filter { today in it.days }
                if (scheduled.isNotEmpty()) KvietaPanel {
                    Text(stringResource(R.string.focus_today_routines), style = MaterialTheme.typography.titleMedium)
                    scheduled.forEach { routine ->
                        TextButton(onClick = { model.start(routine.title, routine.workMinutes, routine.breakMinutes) }) {
                            Text(routine.title)
                        }
                    }
                }
                KvietaPanel {
                    Text(stringResource(R.string.focus_quick_start), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15 to 0, 25 to 5, 50 to 10).forEach { (work, rest) ->
                            FilledTonalButton(onClick = { model.start("", work, rest) }, shape = MaterialTheme.shapes.medium) {
                                Text(stringResource(R.string.focus_quick_minutes, work))
                            }
                        }
                    }
                }
                model.lastDuration?.let { (work, rest) ->
                    TextButton(onClick = { model.start("", work, rest) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.personal_repeat_focus, work, rest))
                    }
                }
                KvietaPanel {
                    val startComputer: ((String, Int) -> Unit)? =
                        if (connection?.canSendFocusToDesktop == true) { title, minutes ->
                            connection.transferFocusToDesktop(java.util.UUID.randomUUID().toString(), minutes * 60L, 0, title.trim())
                        } else null
                    FocusForm(initial = null, saveRoutine = false, startComputer = startComputer) { title, work, rest, _ ->
                        model.start(title, work, rest)
                    }
                }
            }
        }
        1 -> {
            Button(onClick = { routineId = null; editing = true }) { Text(stringResource(R.string.focus_routine_add)) }
            if (data.routines.isEmpty()) Text(stringResource(R.string.focus_routines_empty))
            data.routines.forEach { routine ->
                KvietaPanel {
                    Text(routine.title, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.focus_routine_duration, routine.workMinutes, routine.breakMinutes))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            model.start(routine.title, routine.workMinutes, routine.breakMinutes)
                            tab = 0
                        }, enabled = active == null && connection?.focusTransferInProgress != true) { Text(stringResource(R.string.focus_start)) }
                        TextButton(onClick = { routineId = routine.id; editing = true }) {
                            Text(stringResource(R.string.focus_edit))
                        }
                    }
                }
            }
        }
        2 -> {
            val pcHistory = connection?.snapshot?.focusOutcomes.orEmpty()
            val history = remember(data.history, pcHistory) { mergeFocusOutcomes(data.history, pcHistory) }
            if (history.isEmpty()) Text(stringResource(R.string.focus_history_empty))
            if (data.history.isNotEmpty()) TextButton(onClick = { clearHistory = true }) {
                Text(stringResource(R.string.personal_clear_local_focus))
            }
            val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
            history.take(visibleHistory).forEach { record ->
                KvietaPanel {
                    Text(record.title.ifBlank { stringResource(R.string.focus_heading) }, style = MaterialTheme.typography.titleMedium)
                    Text(format.format(record.finishedAt))
                    Text(stringResource(when (record.source) {
                        FocusDevice.Phone -> R.string.personal_focus_source_phone
                        FocusDevice.Computer -> R.string.focus_pc_nav
                        FocusDevice.Both -> R.string.personal_focus_source_both
                    }), style = MaterialTheme.typography.labelMedium)
                    Text(stringResource(R.string.focus_history_item, displayTime(record.workMillis), displayTime(record.breakMillis)))
                    Text(stringResource(if (record.completed) R.string.focus_completed else R.string.focus_ended_early),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            if (history.size > visibleHistory) {
                TextButton(onClick = { visibleHistory += 20 }) { Text(stringResource(R.string.focus_show_older)) }
            }
        }
    }

    if (editing) {
        val routine = data.routines.firstOrNull { it.id == routineId }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(if (routine == null) R.string.focus_routine_add else R.string.focus_edit)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FocusForm(initial = routine, saveRoutine = true) { title, work, rest, days ->
                        model.saveRoutine(routineId, title, work, rest, days)
                        editing = false
                    }
                    if (routine != null) TextButton(onClick = {
                        model.deleteRoutine(routine.id)
                        editing = false
                    }) { Text(stringResource(R.string.focus_delete)) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.link_cancel)) } },
        )
    }
    if (clearHistory) {
        AlertDialog(onDismissRequest = { clearHistory = false }, title = { Text(stringResource(R.string.focus_history_clear)) },
            confirmButton = { TextButton(onClick = { model.clearHistory(); visibleHistory = 20; clearHistory = false }) {
                Text(stringResource(R.string.focus_delete))
            } }, dismissButton = { TextButton(onClick = { clearHistory = false }) { Text(stringResource(R.string.link_cancel)) } })
    }
    if (discardTransfer) AlertDialog(
        onDismissRequest = { discardTransfer = false },
        title = { Text(stringResource(R.string.focus_handoff_abandon)) },
        text = { Text(stringResource(R.string.focus_handoff_discard_warning)) },
        confirmButton = {
            TextButton(onClick = {
                data.offeredToDesktop?.let { id ->
                    if (model.finishTransferToDesktop(id)) connection?.abandonExpiredFocusTransfer()
                }
                discardTransfer = false
            }) { Text(stringResource(R.string.focus_delete)) }
        },
        dismissButton = { TextButton(onClick = { discardTransfer = false }) { Text(stringResource(R.string.link_cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FocusForm(initial: FocusRoutine?, saveRoutine: Boolean,
    startComputer: ((String, Int) -> Unit)? = null, onSubmit: (String, Int, Int, Set<Int>) -> Unit) {
    var title by rememberSaveable(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var minutes by rememberSaveable(initial?.id) { mutableStateOf((initial?.workMinutes ?: 25).toString()) }
    var rest by rememberSaveable(initial?.id) { mutableStateOf((initial?.breakMinutes ?: 5).toString()) }
    var days by rememberSaveable(initial?.id) { mutableIntStateOf(initial?.days.orEmpty().sumOf { 1 shl it }) }
    val work = minutes.toIntOrNull()
    val breakMinutes = rest.toIntOrNull()
    val valid = work != null && work in 1..180 && breakMinutes != null && breakMinutes in 0..60 &&
        (!saveRoutine || title.isNotBlank())
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(title, { title = it.take(80) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(if (saveRoutine) R.string.focus_routine_name else R.string.focus_intention)) })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, modifier = Modifier.weight(1f),
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text(stringResource(R.string.focus_work_minutes)) })
            OutlinedTextField(rest, { rest = it.filter(Char::isDigit).take(2) }, modifier = Modifier.weight(1f),
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text(stringResource(R.string.focus_break_minutes)) })
        }
        if (saveRoutine) {
            Text(stringResource(R.string.focus_routine_days))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.values().forEach { day ->
                    val bit = 1 shl day.value
                    FilterChip(selected = days and bit != 0, onClick = { days = days xor bit },
                        label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) })
                }
            }
        }
        Button(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = valid,
            shape = MaterialTheme.shapes.medium, onClick = {
            onSubmit(title, requireNotNull(work), requireNotNull(breakMinutes), (1..7).filter { days and (1 shl it) != 0 }.toSet())
        }) {
            Text(stringResource(if (saveRoutine) R.string.focus_save else R.string.focus_start))
        }
        if (startComputer != null) OutlinedButton(
            enabled = work != null && work in 1..180,
            onClick = { work?.let { startComputer(title, it) } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium,
        ) { Text(stringResource(R.string.personal_start_pc_focus)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FocusTimer(active: FocusSession, model: FocusModel) {
    val colors = MaterialTheme.colorScheme
    val compact = LocalConfiguration.current.screenWidthDp < 480
    KvietaMetricSurface(if (active.phase == FocusPhase.WORK) colors.primaryContainer else colors.tertiaryContainer,
        padding = if (compact) 16.dp else 18.dp, spacing = if (compact) 8.dp else 10.dp) {
        val state = when (active.phase) {
            FocusPhase.BREAK_READY -> R.string.focus_break_ready
            FocusPhase.BREAK -> if (active.running) R.string.focus_on_break else R.string.focus_paused
            FocusPhase.WORK -> if (active.running) R.string.focus_work_active else R.string.focus_paused
        }
        Text(stringResource(state), style = MaterialTheme.typography.titleLarge)
        if (active.title.isNotBlank()) Text(active.title, style = MaterialTheme.typography.bodyLarge)
        Text(displayTime(model.remainingMillis, roundUp = true), style = MaterialTheme.typography.displayLarge.copy(
            fontSize = if (compact) 48.sp else 58.sp, lineHeight = if (compact) 55.sp else 65.sp,
            fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
        if (active.phase != FocusPhase.BREAK_READY) {
            val total = if (active.phase == FocusPhase.WORK) active.workTargetMillis else active.breakMinutes * 60_000L
            LinearProgressIndicator(progress = {
                1f - (model.remainingMillis.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
            }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = if (active.phase == FocusPhase.WORK) colors.primary else colors.tertiary,
                trackColor = LocalContentColor.current.copy(alpha = 0.13f), gapSize = 0.dp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (active.phase == FocusPhase.BREAK_READY) {
                Button(onClick = model::startBreak, shape = MaterialTheme.shapes.medium) {
                    Text(stringResource(R.string.focus_start_break))
                }
            } else Button(onClick = model::togglePause, shape = MaterialTheme.shapes.medium) {
                Text(stringResource(if (active.running) R.string.focus_pause else R.string.focus_resume))
            }
            TextButton(onClick = model::finish,
                colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) {
                Text(stringResource(R.string.focus_finish))
            }
        }
    }
}

private fun displayTime(millis: Long, roundUp: Boolean = false): String {
    val seconds = (millis + if (roundUp) 999 else 0) / 1000
    return String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
}
