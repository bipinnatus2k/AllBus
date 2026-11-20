package io.allbus.feature.alert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/**
 * 上车提醒配置弹层内容:站点选择 + 提前分钟分段。
 * 规则落库为 AlertRuleEntity(stopId/routeId/leadMinutes),星期与时间段协议无字段,不在此伪装;
 * [onConfirm] 把选中的站名一并交还,由调用方解析回 stopId(站点名在线路内视为唯一)。
 */
@Composable
fun AlertConfigBottomDialogContent(
    routeName: String,
    stopName: String,
    modifier: Modifier = Modifier,
    stops: List<String> = emptyList(),
    leadMinuteOptions: List<Int> = listOf(1, 3, 5),
    onConfirm: (stopName: String, leadMinutes: Int) -> Unit = { _, _ -> },
    onDismiss: () -> Unit = {},
) {
    var selectedStop by remember { mutableStateOf(stopName) }
    var expanded by remember { mutableStateOf(false) }
    var leadMinutes by remember(leadMinuteOptions) { mutableIntStateOf(leadMinuteOptions.first()) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.alert_config_title, routeName),
            style = MaterialTheme.typography.titleLarge,
        )
        // 站点选择器,默认传入站
        Text(stringResource(R.string.alert_config_stop_label), style = MaterialTheme.typography.labelLarge)
        TextButton(onClick = { expanded = !expanded }) {
            Text(selectedStop)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            stops.forEach { stop ->
                DropdownMenuItem(
                    text = { Text(stop, style = MaterialTheme.typography.bodySmall) },
                    onClick = {
                        selectedStop = stop
                        expanded = false
                    },
                )
            }
        }
        Text(
            stringResource(R.string.alert_config_selected_stop, selectedStop),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // 提前量分段(AlertMachine 语义:eta ≤ leadMinutes 即提醒)
        Text(stringResource(R.string.alert_config_lead_label), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            leadMinuteOptions.forEach { minutes ->
                FilterChip(
                    selected = leadMinutes == minutes,
                    onClick = { leadMinutes = minutes },
                    label = { Text(stringResource(R.string.alert_config_minutes, minutes)) },
                )
            }
        }
        Text(
            stringResource(R.string.alert_config_lead_hint, leadMinutes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.alert_config_cancel))
            }
            Button(onClick = { onConfirm(selectedStop, leadMinutes) }) {
                Text(stringResource(R.string.alert_config_save))
            }
        }
    }
}
