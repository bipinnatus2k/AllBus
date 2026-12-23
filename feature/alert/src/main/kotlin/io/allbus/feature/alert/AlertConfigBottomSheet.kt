package io.allbus.feature.alert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * 上车提醒配置弹层内容:站点选择 + 提前分钟分段。
 * 规则落库为 AlertRuleEntity(stopId/routeId/leadMinutes),星期与时间段协议无字段,不在此伪装;
 * [onConfirm] 把选中的站名一并交还,由调用方解析回 stopId(站点名在线路内视为唯一)。
 * 内部组件迁移(docs/liquid-glass-migration.md §四#17):DropdownMenu→MochiDropdown、
 * FilterChip→MochiChip、Button/TextButton→MochiButton;公开签名保持(home 与 routedetail 双向调用)。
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
            style = MochiTheme.textStyles.titleLarge,
        )
        // 站点选择器,默认传入站(融球菜单从按钮长出,按下即开)
        Text(stringResource(R.string.alert_config_stop_label), style = MochiTheme.textStyles.labelLarge)
        MochiDropdown(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            selected = selectedStop,
            onValueChange = { stop ->
                selectedStop = stop
                expanded = false
            },
            items = stops.map { MochiItem(it) }.toImmutableList(),
        ) {
            Text(selectedStop, style = MochiTheme.textStyles.bodyMedium)
        }
        Text(
            stringResource(R.string.alert_config_selected_stop, selectedStop),
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )

        // 提前量分段(AlertMachine 语义:eta ≤ leadMinutes 即提醒)
        Text(stringResource(R.string.alert_config_lead_label), style = MochiTheme.textStyles.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            leadMinuteOptions.forEach { minutes ->
                MochiChip(
                    label = stringResource(R.string.alert_config_minutes, minutes),
                    selected = leadMinutes == minutes,
                    onClick = { leadMinutes = minutes },
                )
            }
        }
        Text(
            stringResource(R.string.alert_config_lead_hint, leadMinutes),
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            MochiButton(onClick = onDismiss, style = MochiButtonStyle.Text) {
                Text(stringResource(R.string.alert_config_cancel))
            }
            MochiButton(onClick = { onConfirm(selectedStop, leadMinutes) }, style = MochiButtonStyle.ProminentGlass) {
                Text(stringResource(R.string.alert_config_save))
            }
        }
    }
}
