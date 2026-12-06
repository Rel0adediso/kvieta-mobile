package com.kvieta.companion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.kvieta.companion.R

@Composable
internal fun KvietaPageTitle(title: Int, action: @Composable (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val compact = LocalConfiguration.current.screenWidthDp < 480
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)) {
        Box(Modifier.matchParentSize()) {
            Icon(painterResource(R.drawable.ic_kvieta_mark), contentDescription = null,
                tint = colors.primary.copy(alpha = if (compact) 0.075f else 0.10f),
                modifier = Modifier.align(Alignment.CenterEnd).offset(x = 12.dp, y = (-3).dp)
                    .requiredSize(if (compact) 73.dp else 95.dp))
        }
        Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 60.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val headingStyle = MaterialTheme.typography.headlineLarge
            Text(stringResource(title), style = if (compact) headingStyle.copy(fontSize = 31.sp, lineHeight = 37.sp)
                else headingStyle,
                modifier = Modifier.weight(1f).semantics { heading() })
            action?.invoke()
        }
    }
}

@Composable
internal fun KvietaPageAction(onClick: () -> Unit, label: Int) {
    OutlinedButton(onClick = onClick, shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
        Text(stringResource(label))
    }
}

@Composable
internal fun KvietaMetricSurface(tint: Color, padding: Dp = 18.dp, spacing: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = colors.surface,
        contentColor = colors.onSurface, border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth()
            .background(Brush.linearGradient(listOf(lerp(colors.surface, tint, 0.5f), colors.surface)))
            .padding(padding), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

@Composable
internal fun KvietaBottomBar(content: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 10.dp, vertical = 4.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

@Composable
internal fun RowScope.KvietaBottomItem(selected: Boolean, icon: Int, label: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val foreground = if (selected) colors.primary else colors.onSurfaceVariant
    Surface(Modifier.weight(1f).clip(shape).selectable(selected = selected, role = Role.Tab, onClick = onClick),
        color = if (selected) lerp(colors.surfaceContainerLow, colors.secondaryContainer, 0.7f) else Color.Transparent,
        contentColor = foreground,
        border = if (selected) BorderStroke(1.dp, colors.outlineVariant) else null, shape = shape) {
        Column(Modifier.heightIn(min = 52.dp).padding(horizontal = 2.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(21.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
