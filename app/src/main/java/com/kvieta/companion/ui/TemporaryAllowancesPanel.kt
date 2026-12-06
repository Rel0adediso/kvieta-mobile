package com.kvieta.companion.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kvieta.companion.R
import com.kvieta.companion.connection.TemporaryAllowance
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

@Composable
internal fun TemporaryAllowancesPanel(
    computerDay: String, allowances: List<TemporaryAllowance>, canChange: Boolean,
    onChange: (TemporaryAllowance, Boolean) -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var removingId by rememberSaveable { mutableStateOf<String?>(null) }
    val removing = allowances.find { it.id == removingId }
    KvietaPanel {
        Text(stringResource(R.string.allowances_title), style = MaterialTheme.typography.titleLarge)
        if (allowances.isEmpty()) Text(stringResource(R.string.allowances_empty))
        allowances.forEach { item ->
            HorizontalDivider()
            Text(stringResource(R.string.allowance_window, item.date, item.from, item.until),
                style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.allowance_bonus, item.bonusMinutes))
            if (item.note.isNotBlank()) Text(item.note, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { removingId = item.id }, enabled = canChange) {
                Text(stringResource(R.string.allowance_remove))
            }
        }
        Button(onClick = { adding = true }, enabled = canChange) { Text(stringResource(R.string.allowance_add)) }
    }
    if (adding) NewAllowanceDialog(computerDay, canChange, { adding = false }) {
        adding = false
        onChange(it, false)
    }
    if (removing != null) AlertDialog(
        onDismissRequest = { removingId = null },
        title = { Text(stringResource(R.string.allowance_remove)) },
        text = { Text(stringResource(R.string.allowance_window, removing.date, removing.from, removing.until)) },
        confirmButton = {
            TextButton(onClick = { removingId = null; onChange(removing, true) }, enabled = canChange) {
                Text(stringResource(R.string.allowance_remove))
            }
        },
        dismissButton = { TextButton(onClick = { removingId = null }) { Text(stringResource(R.string.link_cancel)) } },
    )
}

@Composable
private fun NewAllowanceDialog(
    computerDay: String, canSave: Boolean, onDismiss: () -> Unit, onSave: (TemporaryAllowance) -> Unit,
) {
    val context = LocalContext.current
    val current = remember(computerDay) { runCatching { LocalDate.parse(computerDay) }.getOrElse { LocalDate.now() } }
    var day by rememberSaveable(computerDay) { mutableStateOf(current.toString()) }
    var from by rememberSaveable { mutableStateOf("18:00") }
    var until by rememberSaveable { mutableStateOf("19:00") }
    var bonus by rememberSaveable { mutableStateOf("30") }
    var note by rememberSaveable { mutableStateOf("") }
    val minutes = bonus.toIntOrNull()
    val format = DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ROOT)

    fun chooseTime(value: String, accept: (String) -> Unit) {
        val time = LocalTime.parse(value)
        TimePickerDialog(context, { _, hour, minute -> accept(LocalTime.of(hour, minute).format(format)) },
            time.hour, time.minute, true).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.allowance_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.allowance_computer_clock))
                OutlinedButton(onClick = {
                    val date = LocalDate.parse(day)
                    val dialog = DatePickerDialog(context, { _, year, month, dateOfMonth ->
                        day = LocalDate.of(year, month + 1, dateOfMonth).toString()
                    }, date.year, date.monthValue - 1, date.dayOfMonth)
                    dialog.datePicker.minDate = current.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    dialog.show()
                }) { Text(day) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { chooseTime(from) { from = it } }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.allowance_start_time, from))
                    }
                    OutlinedButton(onClick = { chooseTime(until) { until = it } }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.allowance_end_time, until))
                    }
                }
                OutlinedTextField(bonus, { bonus = it.filter(Char::isDigit).take(4) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.allowance_minutes)) })
                OutlinedTextField(note, { note = it.take(120) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.allowance_note)) })
            }
        },
        confirmButton = {
            TextButton(enabled = canSave && from != until && minutes != null && minutes in 1..1440, onClick = {
                onSave(TemporaryAllowance(UUID.randomUUID().toString(), day, from, until, requireNotNull(minutes), note))
            }) { Text(stringResource(R.string.allowance_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.link_cancel)) } },
    )
}
