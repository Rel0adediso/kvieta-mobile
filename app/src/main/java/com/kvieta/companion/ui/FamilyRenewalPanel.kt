package com.kvieta.companion.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kvieta.companion.R
import com.kvieta.companion.connection.PcFamilyBudget

@Composable
internal fun FamilyRenewalPanel(budget: PcFamilyBudget?, canSend: Boolean, send: (Int, Int) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    KvietaPanel {
        Text(stringResource(R.string.personal_family_week), style = MaterialTheme.typography.titleMedium)
        Text(if (budget == null) stringResource(R.string.personal_family_setup_first)
            else stringResource(R.string.personal_family_current, budget.day, budget.totalMinutes - budget.phoneMinutes, budget.phoneMinutes))
        if (budget != null) OutlinedButton(enabled = canSend, onClick = { editing = true }) {
            Text(stringResource(R.string.personal_family_renew))
        }
    }
    if (!editing || budget == null) return
    var totalText by rememberSaveable(budget.day) { mutableStateOf(budget.totalMinutes.toString()) }
    var phoneText by rememberSaveable(budget.day) { mutableStateOf(budget.phoneMinutes.toString()) }
    val total = totalText.toIntOrNull()?.takeIf { it in 1..1440 }
    val phone = phoneText.toIntOrNull()?.takeIf { total != null && it in 1..total }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text(stringResource(R.string.personal_family_renew)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.personal_family_explanation))
                OutlinedTextField(totalText, { totalText = it.filter(Char::isDigit).take(4) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.personal_family_total)) })
                OutlinedTextField(phoneText, { phoneText = it.filter(Char::isDigit).take(4) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.personal_family_phone)) })
                if (total != null && phone != null) Text(stringResource(R.string.personal_family_pc, total - phone))
            }
        },
        confirmButton = { Button(enabled = canSend && total != null && phone != null, onClick = {
            if (total != null && phone != null) send(total, phone)
            editing = false
        }) { Text(stringResource(R.string.personal_family_send)) } },
        dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.link_cancel)) } },
    )
}
