package io.allbus.feature.home

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.SiteId
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.designsystem.semantic.RouteBadge
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import java.time.LocalTime
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 「我的关注」详情(工单 11,设计稿 166:484):
 * - 浏览态:顶栏「我的关注」+ 编辑入口;分段(线路/站点)居中紧凑胶囊展示各自收藏,
 *   行点跳详情(带条目 site),长按行呼出上下文菜单(设置到站提醒 / 取消关注),左滑单条取消关注。
 * - 编辑态:顶栏图标变「完成」;分段保留(跨段选择见 [FavoriteEditState] 口径);
 *   行改为「勾选圈 + 线路徽章 + 路名 + 区间」样式,点行切换选中;
 *   底部悬浮胶囊条「全选 + 取消关注 (N)」批量删(N = 总选中)。
 * 列表改普通列表 + 全量收藏流(条目数小),删除后收藏流即时刷新,主页收藏行自动反映。
 */
@Composable
fun FavoriteDetailScreen(
    onNavigateRoute: (String, String, SiteId?) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    onNavigateUp: () -> Unit,
    viewModel: FavoriteDetailViewModel,
    modifier: Modifier = Modifier,
    onGoSearch: () -> Unit = {},
) {
    val state by viewModel.editState.collectAsStateWithLifecycle()
    var alertTarget by remember { mutableStateOf<AlertTarget?>(null) }
    BackHandler(enabled = state.editing, onBack = viewModel::exitEdit)
    Box(modifier = modifier.fillMaxSize()) {
        HomeDetailScaffold(
            panel = HomePanel.FAVORITES,
            titleRes = R.string.home_favorite_title,
            onNavigateUp = if (state.editing) viewModel::exitEdit else onNavigateUp,
            modifier = Modifier.fillMaxSize(),
            actions = {
                FavoriteTopActions(
                    editing = state.editing,
                    hasFavorites = state.all.isNotEmpty(),
                    onEnterEdit = viewModel::enterEdit,
                    onExitEdit = viewModel::exitEdit,
                )
            },
        ) {
            favoriteListContent(
                state = state,
                onSelectSegment = viewModel::selectSegment,
                onGoSearch = onGoSearch,
                callbacks = FavoriteRowCallbacks(
                    observeRowStatic = viewModel::observeRowStatic,
                    observeRowRealtime = viewModel::observeRowRealtime,
                    onToggle = viewModel::toggle,
                    onDeleteOne = viewModel::deleteOne,
                    onNavigateRoute = onNavigateRoute,
                    onNavigateStop = onNavigateStop,
                    onClickClock = { alertTarget = it },
                ),
            )
        }
        if (state.editing) {
            FavoriteEditBar(
                state = state,
                onToggleSelectAll = viewModel::toggleSelectAll,
                onDeleteSelection = viewModel::deleteSelected,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    AlertConfigSheet(target = alertTarget, onDismiss = { alertTarget = null }, onConfirm = onSaveAlertRule)
}

@Composable
private fun FavoriteTopActions(
    editing: Boolean,
    hasFavorites: Boolean,
    onEnterEdit: () -> Unit,
    onExitEdit: () -> Unit,
) {
    if (editing) {
        MochiIconButton(
            onClick = onExitEdit,
            modifier = Modifier.testTag("favorite/done"),
        ) {
            MochiIonicon(
                name = "checkmark",
                contentDescription = stringResource(R.string.home_favorite_done),
                modifier = Modifier.size(22.dp),
            )
        }
    } else {
        MochiIconButton(
            onClick = onEnterEdit,
            enabled = hasFavorites,
            modifier = Modifier.testTag("favorite/edit"),
        ) {
            MochiIonicon(
                name = "create-outline",
                contentDescription = stringResource(R.string.home_favorite_edit),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun FavoriteSegmentControl(
    segment: FavoriteSegment,
    onSelect: (FavoriteSegment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = listOf(
        MochiSegmentedItem(FavoriteSegment.ROUTE, stringResource(R.string.home_favorite_segment_route)),
        MochiSegmentedItem(FavoriteSegment.STOP, stringResource(R.string.home_favorite_segment_stop)),
    ).toImmutableList()
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        MochiSegmentedControl(
            selected = segment,
            onValueChange = onSelect,
            items = items,
        )
    }
}

@Composable
internal fun FavoriteEmptyState(segment: FavoriteSegment, onGoSearch: () -> Unit) {
    val (title, message, action) = when (segment) {
        FavoriteSegment.ROUTE -> Triple(
            stringResource(R.string.home_favorite_empty_route_title),
            stringResource(R.string.home_favorite_empty_route_message),
            stringResource(R.string.home_favorite_empty_route_action),
        )

        FavoriteSegment.STOP -> Triple(
            stringResource(R.string.home_favorite_empty_stop_title),
            stringResource(R.string.home_favorite_empty_stop_message),
            stringResource(R.string.home_favorite_empty_stop_action),
        )
    }
    MochiEmptyState(
        title = title,
        message = message,
        icon = {
            MochiIonicon(
                name = if (segment == FavoriteSegment.ROUTE) "bus" else "location",
                modifier = Modifier.padding(8.dp),
            )
        },
        action = {
            MochiButton(onClick = onGoSearch, modifier = Modifier.testTag("favorite/empty-search")) {
                Text(action)
            }
        },
        modifier = Modifier.testTag("favorite/empty"),
    )
}

/** 「我的关注」行回调集合(真实屏与预览共用,避免列表/行函数参数过多)。 */
private data class FavoriteRowCallbacks(
    val observeRowStatic: (FavoriteEntry) -> Flow<HomeRow>,
    val observeRowRealtime: (FavoriteEntry) -> Flow<RowRealtime>,
    val onToggle: (FavoriteEntry) -> Unit,
    val onDeleteOne: (FavoriteEntry) -> Unit,
    val onNavigateRoute: (String, String, SiteId?) -> Unit,
    val onNavigateStop: (String, SiteId?) -> Unit,
    val onClickClock: (AlertTarget) -> Unit,
)

private fun LazyListScope.favoriteListContent(
    state: FavoriteEditState,
    onSelectSegment: (FavoriteSegment) -> Unit,
    onGoSearch: () -> Unit,
    callbacks: FavoriteRowCallbacks,
) {
    item(key = "favorite-segment") {
        FavoriteSegmentControl(
            segment = state.segment,
            onSelect = onSelectSegment,
            modifier = Modifier.testTag("favorite/segment"),
        )
    }
    if (state.visible.isEmpty()) {
        item(key = "favorite-empty") {
            FavoriteEmptyState(segment = state.segment, onGoSearch = onGoSearch)
        }
    } else if (state.editing) {
        item(key = "favorite-edit-card") {
            MochiListCard(
                modifier = Modifier.padding(horizontal = 16.dp),
                showDividers = false,
            ) {
                Column {
                    state.visible.forEach { entry ->
                        key(entry.rowKey()) {
                            FavoriteEntryRow(entry = entry, state = state, callbacks = callbacks)
                        }
                    }
                }
            }
        }
    } else {
        items(state.visible, key = { it.rowKey() }, contentType = { it.type.raw }) { entry ->
            FavoriteEntryRow(entry = entry, state = state, callbacks = callbacks)
        }
    }
    if (state.editing) {
        item(key = "favorite-edit-bar-clearance") {
            Spacer(Modifier.height(80.dp))
        }
    }
}

@Composable
private fun FavoriteEntryRow(
    entry: FavoriteEntry,
    state: FavoriteEditState,
    callbacks: FavoriteRowCallbacks,
) {
    val selected = entry.rowKey() in state.selectedKeys
    val unfollowLabel = stringResource(R.string.home_favorite_unfollow_one)
    val deleteColor = MochiTheme.colorScheme.error
    val row: @Composable () -> Unit = {
        val initial = remember(entry) { entry.staticRow() }
        val rowState = remember(entry) { callbacks.observeRowStatic(entry) }
            .collectAsStateWithLifecycle(initialValue = initial)
        if (state.editing) {
            FavoriteEditRow(
                entry = entry,
                row = rowState.value,
                selected = selected,
                onToggle = { callbacks.onToggle(entry) },
            )
        } else {
            val extraMenuItems = listOf(
                MochiItem(
                    label = unfollowLabel,
                    destructive = true,
                    icon = { tint ->
                        MochiIonicon(name = "trash", contentDescription = null, tint = tint)
                    },
                    onClick = { callbacks.onDeleteOne(entry) },
                ),
            )
            HomeRowListItem(
                row = rowState.value,
                realtimeFlow = remember(entry) { callbacks.observeRowRealtime(entry) },
                onClickRoute = { callbacks.onNavigateRoute(entry.refId, entry.name, entry.site) },
                onClickStop = { callbacks.onNavigateStop(entry.refId, entry.site) },
                onClickClock = callbacks.onClickClock,
                extraMenuItems = extraMenuItems,
            )
        }
    }
    val actions = listOf(
        MochiSwipeAction(
            label = unfollowLabel,
            color = deleteColor,
            onClick = { callbacks.onDeleteOne(entry) },
            contentColor = Color.White,
            removesRow = true,
        ),
    )
    MochiSwipeRow(actions = actions, modifier = Modifier.testTag("favorite/row-${entry.rowKey()}")) { row() }
}

/** 编辑态行:勾选圈 + 线路徽章 + 路名标题 + 起终点区间副标题(设计稿 166:484)。 */
@Composable
private fun FavoriteEditRow(
    entry: FavoriteEntry,
    row: HomeRow,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    val route = (row as? HomeRow.Route)?.state
    val title = entry.name.ifBlank { route?.routeName.orEmpty() }
    val range = route?.let { state ->
        val origin = state.stops.firstOrNull()?.name ?: state.refStopName
        val destination = state.stops.lastOrNull()?.name ?: state.headsign
        if (origin != null && destination != null) {
            stringResource(R.string.home_card_route_range, origin, destination)
        } else {
            null
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MochiCheckbox(
            checked = selected,
            onCheckedChange = { onToggle() },
            modifier = Modifier
                .size(24.dp)
                .testTag("favorite/check-${entry.rowKey()}"),
        )
        if (entry.type == FavoriteKind.ROUTE) {
            RouteBadge(routeName = entry.refId.takeIf { it.isNotBlank() } ?: route?.routeName.orEmpty())
        } else {
            MochiIonicon(
                name = "location",
                tint = MochiTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = if (entry.type == FavoriteKind.ROUTE) {
                range
            } else {
                stringResource(R.string.home_favorite_stop_kind)
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 编辑态底部悬浮胶囊条:蓝色「全选」文字按钮 + 右侧红色实心「取消关注 (N)」胶囊。 */
@Composable
private fun FavoriteEditBar(
    state: FavoriteEditState,
    onToggleSelectAll: () -> Unit,
    onDeleteSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val allSelected = state.allVisibleSelected
    val cs = MochiTheme.colorScheme
    val filledColors = MochiButtonDefaults.colors(MochiButtonStyle.Filled)
    val deleteColors = filledColors.copy(
        container = cs.error,
        content = cs.onError,
        disabledContainer = cs.error.copy(alpha = 0.3f),
        disabledContent = cs.onError.copy(alpha = 0.7f),
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            .shadow(8.dp, MochiCapsule)
            .background(MochiDefaults.groupedContainer(), MochiCapsule)
            .padding(6.dp)
            .testTag("favorite/edit-bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MochiButton(
            onClick = onToggleSelectAll,
            enabled = state.visible.isNotEmpty(),
            style = MochiButtonStyle.Text,
            modifier = Modifier.weight(1f).testTag("favorite/select-all-check"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        ) {
            Text(
                text = stringResource(
                    if (allSelected) R.string.home_favorite_unselect_all else R.string.home_favorite_select_all,
                ),
                style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
        MochiButton(
            onClick = onDeleteSelection,
            enabled = state.selectedCount > 0,
            style = MochiButtonStyle.Filled,
            colors = deleteColors,
            modifier = Modifier.weight(1.6f).testTag("favorite/delete-selected"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        ) {
            Text(
                text = stringResource(R.string.home_favorite_unfollow_count, state.selectedCount),
                style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class FavoriteDetailViewModel(
    private val favorites: FavoriteRepository,
    private val rows: TransitRowRepository,
    preview: HomePanelPreview,
    scope: CoroutineScope? = null,
) : ViewModel() {

    /** 过渡种子:主页预览快照(构造时定型);全量流未到时先按当前分段展示。 */
    val seedFavorites: List<FavoriteEntry> = preview.favorites

    private val editScope: CoroutineScope = scope ?: viewModelScope
    private val localState = MutableStateFlow(
        FavoriteEditState(all = seedFavorites),
    )

    /** 编辑态状态(两态 + 分段 + 选择 + 全量收藏);收藏流刷新自动剪除失效选择。
     * Eagerly:本地选择变更要靠本流回写 localState 的合并结果,WhileSubscribed 在无订阅者时
     * 会冻结上游导致 toggle/selectSegment 与 deleteSelected 的快照过期(单测已复现)。 */
    val editState: StateFlow<FavoriteEditState> = combine(
        localState,
        favorites.allFavorites(),
    ) { local, entries -> local.onFavoritesChanged(entries) }
        .stateIn(editScope, SharingStarted.Eagerly, FavoriteEditState(all = seedFavorites))

    // 兼容旧引用(分页已下线,列表改全量流)
    val data: StateFlow<FavoriteEditState> = editState

    fun enterEdit() {
        localState.value = localState.value.enterEdit()
    }

    fun exitEdit() {
        localState.value = localState.value.exitEdit()
    }

    fun selectSegment(segment: FavoriteSegment) {
        localState.value = localState.value.selectSegment(segment)
    }

    fun toggle(entry: FavoriteEntry) {
        localState.value = localState.value.toggle(entry)
    }

    fun toggleSelectAll() {
        localState.value = localState.value.toggleSelectAllVisible()
    }

    /** 批量删除当前选中(N = 总选中,跨分段);删后保持编辑态并清空选择,不弹确认。
     * 删除集合取已合并状态(editState,含收藏流的最新全量),避免本地状态尚未与收藏流对齐时漏删。 */
    fun deleteSelected() {
        val entries = editState.value.selectedEntries
        if (entries.isEmpty()) return
        localState.value = localState.value.afterBatchDelete()
        editScope.launch { favorites.deleteFavorites(entries) }
    }

    /** 单条取消关注(侧滑触发);不弹确认,选择中摘除该条。 */
    fun deleteOne(entry: FavoriteEntry) {
        localState.value = localState.value.afterSingleDelete(entry)
        editScope.launch { favorites.deleteFavorite(entry) }
    }

    /** 行静态流:线路(收藏时记录的参照站/方向)或站点。 */
    fun observeRowStatic(entry: FavoriteEntry): Flow<HomeRow> = rows.favoriteRowStatic(entry)

    /** 行实时流:参照站到站或首条到站。 */
    fun observeRowRealtime(entry: FavoriteEntry): Flow<RowRealtime> = rows.favoriteRowRealtime(entry)
}

// region Preview

/** 整屏预览:真屏同一 [HomeDetailScaffold] + 分段 + 行 + 悬浮编辑底栏(样本驱动)。 */
@Composable
private fun FavoriteDetailPreviewContent(state: FavoriteEditState) {
    Box(Modifier.fillMaxSize()) {
        HomeDetailScaffold(
            panel = HomePanel.FAVORITES,
            titleRes = R.string.home_favorite_title,
            onNavigateUp = {},
            modifier = Modifier.fillMaxSize(),
            actions = {
                FavoriteTopActions(
                    editing = state.editing,
                    hasFavorites = state.all.isNotEmpty(),
                    onEnterEdit = {},
                    onExitEdit = {},
                )
            },
        ) {
            favoriteListContent(
                state = state,
                onSelectSegment = {},
                onGoSearch = {},
                callbacks = FavoriteRowCallbacks(
                    observeRowStatic = ::previewFavoriteRow,
                    observeRowRealtime = ::previewFavoriteRealtime,
                    onToggle = {},
                    onDeleteOne = {},
                    onNavigateRoute = { _, _, _ -> },
                    onNavigateStop = { _, _ -> },
                    onClickClock = {},
                ),
            )
        }
        if (state.editing) {
            FavoriteEditBar(
                state = state,
                onToggleSelectAll = {},
                onDeleteSelection = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** 浏览态整屏:顶栏「我的关注」+ 编辑入口 + 居中分段 + 3 条关注线路。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FavoriteBrowsePreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            FavoriteDetailPreviewContent(FavoriteEditState(all = previewFavoriteEntries()))
        }
    }
}

/** 编辑态整屏:居中分段 + 勾选圈/徽章行 + 悬浮底栏「全选 / 取消关注 (2)」。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FavoriteEditPreview() {
    AllBusTheme(isDynamicColor = false) {
        val entries = previewFavoriteEntries()
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            FavoriteDetailPreviewContent(
                FavoriteEditState(
                    editing = true,
                    selectedKeys = setOf(entries[0].rowKey(), entries[2].rowKey()),
                    all = entries,
                ),
            )
        }
    }
}

/** 空态整屏:线路分段无关注(States 文案)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FavoriteEmptyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            FavoriteDetailPreviewContent(FavoriteEditState())
        }
    }
}

private fun previewFavoriteEntries(): List<FavoriteEntry> = listOf(
    FavoriteEntry(type = FavoriteKind.ROUTE, refId = "B737", name = "B737 路", refStopId = StopId("s-B737")),
    FavoriteEntry(type = FavoriteKind.ROUTE, refId = "M245", name = "M245 路", refStopId = StopId("s-M245")),
    FavoriteEntry(type = FavoriteKind.ROUTE, refId = "E19", name = "E19 路", refStopId = StopId("s-E19")),
)

private fun previewFavoriteRow(entry: FavoriteEntry): Flow<HomeRow> {
    val (origin, destination) = when (entry.refId) {
        "B737" -> "科技园总站" to "世界之窗"
        "M245" -> "深大地铁站" to "高新园"
        else -> "高新园" to "世界之窗"
    }
    return flowOf(
        HomeRow.Route(
            RouteRowState(
                key = entry.rowKey(),
                routeId = RouteId(entry.refId),
                routeName = entry.name,
                refStopId = entry.refStopId,
                refStopName = origin,
                headsign = destination,
                stops = listOf(
                    StopOnRoute(StopId("s-${entry.refId}-0"), origin, 0),
                    StopOnRoute(StopId("s-${entry.refId}-1"), destination, 1),
                ),
                firstBus = LocalTime.of(6, 0),
                lastBus = LocalTime.of(22, 30),
            ),
        ),
    )
}

private fun previewFavoriteRealtime(entry: FavoriteEntry): Flow<RowRealtime> = flowOf(
    RowRealtime.Ready(
        arrival = when (entry.refId) {
            "B737" -> Arrival(eta = Eta.In(3), stopsAway = 2)
            "M245" -> Arrival(eta = Eta.In(12), stopsAway = 4)
            else -> Arrival(eta = Eta.AtStop, stopsAway = 0)
        },
    ),
)

// endregion
