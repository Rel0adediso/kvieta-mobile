package com.kvieta.companion.usage

import android.content.Intent
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kvieta.companion.KvietaPreferences
import com.kvieta.companion.R
import com.kvieta.companion.connection.ConnectionModel
import com.kvieta.companion.connection.LinkStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonalSettingsDialog(
    usage: PhoneUsageModel,
    connection: ConnectionModel?,
    notificationsEnabled: Boolean,
    enableNotifications: (() -> Unit)?,
    openData: () -> Unit,
    openUsage: () -> Unit,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    var theme by remember { mutableIntStateOf(KvietaPreferences.theme(context)) }
    val connectionLabel = stringResource(when {
        connection?.saved != true -> R.string.personal_health_unpaired
        connection.status == LinkStatus.CONNECTED -> R.string.personal_health_connected
        else -> R.string.personal_health_disconnected
    })
    val tracking = stringResource(if (usage.allowed) R.string.personal_health_usage_on else R.string.personal_health_usage_off)
    val notices = stringResource(if (notificationsEnabled) R.string.notifications_on else R.string.notifications_off)
    val observed = connection?.snapshot?.observedAt?.let { value ->
        runCatching { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
            .format(Instant.parse(value)) }.getOrNull()
    }
    val observation = observed?.let { stringResource(R.string.personal_health_observed, it) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.personal_options)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.personal_appearance), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM to R.string.personal_theme_system,
                        AppCompatDelegate.MODE_NIGHT_NO to R.string.personal_theme_light,
                        AppCompatDelegate.MODE_NIGHT_YES to R.string.personal_theme_dark,
                    ).forEach { (mode, label) ->
                        FilterChip(theme == mode, {
                            theme = mode
                            KvietaPreferences.setTheme(context, mode)
                        }, label = { Text(stringResource(label)) })
                    }
                }
                val language = KvietaPreferences.language(context)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(language == "tr", { KvietaPreferences.setLanguage(context, "tr"); dismiss() }, label = { Text("Türkçe") })
                    FilterChip(language == "en", { KvietaPreferences.setLanguage(context, "en"); dismiss() }, label = { Text("English") })
                }
                HorizontalDivider()
                Text(stringResource(R.string.personal_health), style = MaterialTheme.typography.titleMedium)
                Text(connectionLabel)
                observation?.let { Text(it) }
                Text(tracking)
                Text(notices)
                if (!usage.allowed) TextButton(onClick = openUsage) { Text(stringResource(R.string.personal_open_usage)) }
                if (!notificationsEnabled && enableNotifications != null)
                    TextButton(onClick = enableNotifications) { Text(stringResource(R.string.usage_enable_reminders)) }
                TextButton(onClick = {
                    val text = listOfNotNull(connectionLabel, observation, tracking, notices,
                        "Android ${android.os.Build.VERSION.RELEASE}").joinToString("\n")
                    val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(Intent.createChooser(share, null))
                }) { Text(stringResource(R.string.personal_share_health)) }
                HorizontalDivider()
                TextButton(onClick = openData) { Text(stringResource(R.string.personal_data)) }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.understood)) } },
    )
}
