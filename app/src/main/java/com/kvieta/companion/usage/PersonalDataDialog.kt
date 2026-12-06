package com.kvieta.companion.usage

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kvieta.companion.R
import com.kvieta.companion.focus.FocusModel
import com.kvieta.companion.focus.FocusRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonalDataDialog(usage: PhoneUsageModel, focus: FocusModel, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var range by rememberSaveable { mutableIntStateOf(30) }
    var includeApps by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    var deletion by rememberSaveable { mutableStateOf<DataScope?>(null) }
    val export: (Uri?, Boolean) -> Unit = { uri, json ->
        if (uri == null) exporting = false else scope.launch {
            try {
                val focusRows = focus.data.history
                val count = range
                val appBreakdown = includeApps
                withContext(Dispatchers.IO) {
                    val today = LocalDate.now()
                    val start = if (count == 0) LocalDate.MIN else today.minusDays(count.toLong() - 1)
                    val phoneDays = PhoneUsageStore(context).days().filter { it.day in start..today }.sortedBy { it.day }
                    val records = focusRows.filter { it.finishedAt.atZone(ZoneId.systemDefault()).toLocalDate() in start..today }
                    val contents = if (json) exportJson(phoneDays, records, appBreakdown) else exportCsv(phoneDays, records, appBreakdown)
                    requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter(Charsets.UTF_8).use { it.write(contents) }
                }
                status = R.string.personal_export_done
            } catch (ex: CancellationException) { throw ex }
            catch (_: Exception) { status = R.string.personal_export_failed }
            finally { exporting = false }
        }
    }
    val csvPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { export(it, false) }
    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { export(it, true) }
    var restore by remember { mutableStateOf<PersonalBackup?>(null) }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) exporting = false else scope.launch {
            try {
                val settings = PersonalBackup(usage.plan, usage.appGoals, focus.data.routines)
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter(Charsets.UTF_8)
                        .use { it.write(settings.json()) }
                }
                status = R.string.personal_export_done
            } catch (ex: CancellationException) { throw ex }
            catch (_: Exception) { status = R.string.personal_export_failed }
            finally { exporting = false }
        }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) exporting = false else scope.launch {
            try {
                restore = withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { file -> PersonalBackup.read(file) }
                }
            } catch (ex: CancellationException) { throw ex }
            catch (_: Exception) { status = R.string.personal_restore_failed }
            finally { exporting = false }
        }
    }
    val close = { if (!exporting) dismiss() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.personal_data)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.personal_data_description))
                Text(stringResource(R.string.personal_retention), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(30, 60, 90).forEach { days ->
                        FilterChip(usage.retentionDays == days, { usage.saveRetention(days) }, enabled = !usage.sampling,
                            label = { Text(stringResource(R.string.usage_number_of_days, days)) })
                    }
                }
                HorizontalDivider()
                Text(stringResource(R.string.personal_export), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(7, 30, 0).forEach { days ->
                        FilterChip(range == days, { range = days }, enabled = !exporting,
                            label = { Text(if (days == 0) stringResource(R.string.personal_all_days)
                                else stringResource(R.string.usage_number_of_days, days)) })
                    }
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(includeApps, { includeApps = it }, enabled = !exporting)
                    Text(stringResource(R.string.personal_include_apps))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(enabled = !exporting, onClick = {
                        exporting = true
                        csvPicker.launch("kvieta-${LocalDate.now()}.csv")
                    }) { Text("CSV") }
                    OutlinedButton(enabled = !exporting, onClick = {
                        exporting = true
                        jsonPicker.launch("kvieta-${LocalDate.now()}.json")
                    }) { Text("JSON") }
                }
                Text(stringResource(R.string.personal_backup), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.personal_backup_details))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(enabled = !exporting && !focus.loading, onClick = {
                        exporting = true
                        backupPicker.launch("kvieta-personal.json")
                    }) { Text(stringResource(R.string.personal_backup_save)) }
                    OutlinedButton(enabled = !exporting && !focus.loading, onClick = {
                        exporting = true
                        restorePicker.launch(arrayOf("application/json", "text/plain"))
                    }) { Text(stringResource(R.string.personal_backup_open)) }
                }
                status?.let { Text(stringResource(it)) }
                HorizontalDivider()
                TextButton(onClick = { deletion = DataScope.Usage }, enabled = !usage.sampling && !exporting) {
                    Text(stringResource(R.string.usage_history_clear))
                }
                TextButton(onClick = { deletion = DataScope.Focus }, enabled = !focus.loading && !exporting) {
                    Text(stringResource(R.string.focus_history_clear))
                }
                TextButton(onClick = { deletion = DataScope.Rhythm }, enabled = !exporting) {
                    Text(stringResource(R.string.personal_reset_rhythm))
                }
            }
        },
        confirmButton = { TextButton(enabled = !exporting, onClick = close) { Text(stringResource(R.string.understood)) } },
    )
    restore?.let { backup ->
        AlertDialog(
            onDismissRequest = { restore = null },
            title = { Text(stringResource(R.string.personal_backup_open)) },
            text = { Text(stringResource(R.string.personal_restore_confirm, backup.plan.days.size, backup.appGoals.size,
                backup.routines.size)) },
            confirmButton = { Button(onClick = {
                if (focus.importRoutines(backup.routines)) {
                    usage.importPlanAndGoals(backup)
                    status = R.string.personal_restore_done
                } else status = R.string.personal_restore_failed
                restore = null
            }) { Text(stringResource(R.string.personal_backup_apply)) } },
            dismissButton = { TextButton(onClick = { restore = null }) { Text(stringResource(R.string.link_cancel)) } },
        )
    }
    deletion?.let { item ->
        AlertDialog(
            onDismissRequest = { deletion = null },
            title = { Text(stringResource(when (item) {
                DataScope.Usage -> R.string.usage_history_clear
                DataScope.Focus -> R.string.focus_history_clear
                DataScope.Rhythm -> R.string.personal_reset_rhythm
            })) },
            confirmButton = { Button(onClick = {
                when (item) {
                    DataScope.Usage -> usage.clearHistory()
                    DataScope.Focus -> focus.clearHistory()
                    DataScope.Rhythm -> usage.resetRhythm()
                }
                deletion = null
            }) { Text(stringResource(R.string.focus_delete)) } },
            dismissButton = { TextButton(onClick = { deletion = null }) { Text(stringResource(R.string.link_cancel)) } },
        )
    }
}

private enum class DataScope { Usage, Focus, Rhythm }

private fun exportJson(days: List<PhoneUsageDay>, focus: List<FocusRecord>, includeApps: Boolean): String =
    JSONObject().put("schema", 1).put("screen", JSONArray(days.map { day ->
        JSONObject().put("day", day.day.toString()).put("zone", day.zone).put("screenMillis", day.screenMillis)
            .apply { if (includeApps) put("applications", JSONObject(day.applications)) }
    })).put("focus", JSONArray(focus.map { record ->
        JSONObject().put("finishedAt", record.finishedAt.toString()).put("workMillis", record.workMillis)
            .put("breakMillis", record.breakMillis).put("completed", record.completed)
    })).toString(2)

private fun exportCsv(days: List<PhoneUsageDay>, focus: List<FocusRecord>, includeApps: Boolean): String = buildString {
    appendLine("kind,date,zone,package,duration_ms,break_ms,completed")
    for (day in days) {
        appendLine("screen,${day.day},${day.zone},,${day.screenMillis},,")
        if (includeApps) for ((id, millis) in day.applications.toSortedMap()) {
            val quote = 34.toChar()
            val safeId = id.replace(quote.toString(), "${quote}${quote}")
            appendLine("app,${day.day},${day.zone},$quote$safeId$quote,$millis,,")
        }
    }
    for (record in focus) appendLine("focus,${record.finishedAt},UTC,,${record.workMillis},${record.breakMillis},${record.completed}")
}
