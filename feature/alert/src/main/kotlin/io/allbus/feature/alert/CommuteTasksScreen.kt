package io.allbus.feature.alert

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.alerting.CommuteRepeat
import io.allbus.core.alerting.CommuteRoute
import io.allbus.core.alerting.CommuteTask
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.theme.AllBusTheme
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedItem
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.theme.MochiTheme

/** 列表/编辑页分组卡间距(与设置页 §5.1 节奏一致)。 */
private val CommuteItemSpacing = 12.dp

/** 子页滚动内容留白;详情页压栈不显示 dock,底部留 24dp 即可。 */
private val CommuteContentPadding =
    PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp)

/**
 * 定时通勤推送列表页(工单 14):导航栏返回 + 标题 + 右上角新建;
 * 每条任务一行(站点名 + 推送线路名、摘要「工作日 08:00」、启用开关),
 * 点击进编辑页,启用开关直接落库(协调器自动重排/撤销)。
 *
 * 空态显示引导文案 + 新建按钮。
 */
@Composable
fun CommuteTasksScreen(
    viewModel: CommuteTasksViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    onOpenTask: (Long) -> Unit = {},
    onCreateTask: () -> Unit = {},
) {
    val tasks by viewModel.uiState.collectAsStateWithLifecycle()
    CommuteTasksContent(
        tasks = tasks,
        modifier = modifier,
        onNavigateUp = onNavigateUp,
        onOpenTask = onOpenTask,
        onCreateTask = onCreateTask,
        onEnabledChange = viewModel::setEnabled,
    )
}

@Composable
internal fun CommuteTasksContent(
    tasks: List<CommuteTask>,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    onOpenTask: (Long) -> Unit = {},
    onCreateTask: () -> Unit = {},
    onEnabledChange: (Long, Boolean) -> Unit = { _, _ -> },
) {
    val listHeader = stringResource(R.string.commute_tasks_title)
    AppScaffold(
        modifier = modifier,
        title = stringResource(R.string.commute_tasks_title),
        navigationIcon = {
            MochiBarIconButton(onClick = onNavigateUp) {
                MochiIonicon(name = "chevron-back", contentDescription = null)
            }
        },
        actions = {
            MochiBarIconButton(
                onClick = onCreateTask,
                modifier = Modifier.testTag("commute/create"),
            ) {
                MochiIonicon(
                    name = "add",
                    contentDescription = stringResource(R.string.commute_tasks_new_cd),
                )
            }
        },
    ) {
        CompositionLocalProvider(LocalMochiListItemSpacing provides CommuteItemSpacing) {
            if (tasks.isEmpty()) {
                CommuteTasksEmpty(onCreateTask = onCreateTask)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().testTag("commute/list"),
                    contentPadding = CommuteContentPadding,
                    verticalArrangement = Arrangement.spacedBy(CommuteItemSpacing),
                ) {
                    mochiListSection(key = "tasks", header = listHeader) {
                        items(tasks, key = { it.id }) { task ->
                            CommuteTaskRow(
                                task = task,
                                onOpenTask = onOpenTask,
                                onEnabledChange = onEnabledChange,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommuteTaskRow(
    task: CommuteTask,
    onOpenTask: (Long) -> Unit,
    onEnabledChange: (Long, Boolean) -> Unit,
) {
    val routesLabel = task.routes.joinToString(stringResource(R.string.commute_route_separator)) { it.name }
    val summary = stringResource(
        R.string.commute_summary_format,
        stringResource(commuteRepeatLabelRes(task.repeat)),
        formatCommuteTime(task.hour, task.minute),
    )
    val subtitle = if (routesLabel.isBlank()) {
        summary
    } else {
        stringResource(R.string.commute_summary_format, routesLabel, summary)
    }
    MochiListRow(
        title = task.stopName,
        subtitle = subtitle,
        onClick = { onOpenTask(task.id) },
        chevron = true,
        modifier = Modifier.testTag("commute/task/${task.id}"),
        trailing = {
            MochiSwitch(
                checked = task.enabled,
                onCheckedChange = { enabled -> onEnabledChange(task.id, enabled) },
                modifier = Modifier.testTag("commute/task/${task.id}/switch"),
            )
        },
    )
}

@Composable
private fun CommuteTasksEmpty(onCreateTask: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp).testTag("commute/empty"),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.commute_tasks_empty),
                style = MochiTheme.textStyles.bodyLarge,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            MochiButton(
                onClick = onCreateTask,
                modifier = Modifier.padding(top = 16.dp).testTag("commute/empty-create"),
            ) {
                Text(stringResource(R.string.commute_tasks_create))
            }
        }
    }
}

// region Preview

@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CommuteTasksPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CommuteTasksContent(tasks = previewCommuteTasks())
        }
    }
}

@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CommuteTasksEmptyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CommuteTasksContent(tasks = emptyList())
        }
    }
}

internal fun previewCommuteTasks(): List<CommuteTask> = listOf(
    CommuteTask(
        id = 1,
        stopId = "s-1",
        stopName = "科技园②站",
        routes = listOf(CommuteRoute("r-1", "B737"), CommuteRoute("r-2", "M245")),
        hour = 8,
        minute = 0,
        repeat = CommuteRepeat.WEEKDAYS,
        enabled = true,
    ),
    CommuteTask(
        id = 2,
        stopId = "s-2",
        stopName = "深大地铁站",
        routes = listOf(CommuteRoute("r-3", "E19")),
        hour = 7,
        minute = 30,
        repeat = CommuteRepeat.DAILY,
        enabled = false,
    ),
)

// endregion

/** 底部留白辅助:编辑页分段控件在 LazyColumn 中复用同一常量(见 CommuteTaskEditScreen)。 */
internal fun commuteBottomPadding(): PaddingValues = CommuteContentPadding

/** 供编辑页复用的重复方式分段控件(值模型,避免各屏直接依赖下标约定)。 */
@Composable
internal fun CommuteRepeatSegmented(
    selected: CommuteRepeat,
    onValueChange: (CommuteRepeat) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = CommuteRepeatOrder.map { repeat ->
        MochiSegmentedItem(repeat, stringResource(commuteRepeatLabelRes(repeat)))
    }.toImmutableList()
    MochiSegmentedControl(
        selected = selected,
        onValueChange = onValueChange,
        items = items,
        modifier = modifier,
    )
}
