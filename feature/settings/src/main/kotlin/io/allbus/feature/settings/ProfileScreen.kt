package io.allbus.feature.settings

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.theme.MochiTheme

/** 「我的」页卡片间距(§5.1 间距节奏;LazyColumn spacedBy 与 mochiListSection 同值)。 */
private val ProfileItemSpacing = 12.dp

/** 「我的」页滚动内容留白;底部让开悬浮 dock(骨架已按 LocalMochiBottomBarInset 让出整体高度)。 */
private val ProfileContentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp)

/**
 * 「我的」页(方案 §0 Q4 / §3.3 S1,设计稿「我的」):
 * - 顶部标题「我的」;
 * - 统计卡两列:关注线路 / 关注站点(「出行次数」列已删);
 * - 菜单卡:我的关注(右侧「N 条线路」)/ 通勤与提醒 / 历史行程 / 设置(「常用地点」行已删)。
 * 无收藏时统计为 0,不设整页空态。
 */
@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    modifier: Modifier = Modifier,
    onNavigateToFavorites: () -> Unit = {},
    onNavigateToNotificationSettings: () -> Unit = {},
    onNavigateToHistory: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ProfileContent(
        state = state,
        onNavigateToFavorites = onNavigateToFavorites,
        onNavigateToNotificationSettings = onNavigateToNotificationSettings,
        onNavigateToHistory = onNavigateToHistory,
        onNavigateToSettings = onNavigateToSettings,
        modifier = modifier,
    )
}

/** 「我的」页无状态内容,供 [ProfileScreen] 与预览复用。 */
@Composable
internal fun ProfileContent(
    state: ProfileUiState,
    onNavigateToFavorites: () -> Unit,
    onNavigateToNotificationSettings: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppScaffold(
        modifier = modifier,
        title = stringResource(R.string.profile_title),
    ) {
        CompositionLocalProvider(LocalMochiListItemSpacing provides ProfileItemSpacing) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = ProfileContentPadding,
                verticalArrangement = Arrangement.spacedBy(ProfileItemSpacing),
            ) {
                item(key = "stats") {
                    ProfileStatsCard(state)
                }
                mochiListSection(key = "profile-menu") {
                    row(key = "favorites") {
                        MochiListRow(
                            title = stringResource(R.string.profile_menu_favorites),
                            value = stringResource(R.string.profile_favorites_count, state.favoriteRouteCount),
                            onClick = onNavigateToFavorites,
                            chevron = true,
                            modifier = Modifier.testTag("profile/menu/favorites"),
                        )
                    }
                    row(key = "commute") {
                        MochiListRow(
                            title = stringResource(R.string.profile_menu_commute),
                            onClick = onNavigateToNotificationSettings,
                            chevron = true,
                            modifier = Modifier.testTag("profile/menu/commute"),
                        )
                    }
                    row(key = "history") {
                        MochiListRow(
                            title = stringResource(R.string.profile_menu_history),
                            onClick = onNavigateToHistory,
                            chevron = true,
                            modifier = Modifier.testTag("profile/menu/history"),
                        )
                    }
                    row(key = "settings") {
                        MochiListRow(
                            title = stringResource(R.string.profile_menu_settings),
                            onClick = onNavigateToSettings,
                            chevron = true,
                            modifier = Modifier.testTag("profile/menu/settings"),
                        )
                    }
                }
            }
        }
    }
}

/** 统计卡:关注线路 / 关注站点两列(第三列「出行次数」按 §3.3 S1 删除)。 */
@Composable
private fun ProfileStatsCard(
    state: ProfileUiState,
    modifier: Modifier = Modifier,
) {
    MochiListCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("profile/stats"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProfileStat(
                value = state.favoriteRouteCount,
                label = stringResource(R.string.profile_stat_routes),
                valueTestTag = "profile/stat/routes/value",
                modifier = Modifier.weight(1f).testTag("profile/stat/routes"),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(32.dp)
                    .background(MochiTheme.colorScheme.outlineVariant),
            )
            ProfileStat(
                value = state.favoriteStopCount,
                label = stringResource(R.string.profile_stat_stops),
                valueTestTag = "profile/stat/stops/value",
                modifier = Modifier.weight(1f).testTag("profile/stat/stops"),
            )
        }
    }
}

@Composable
private fun ProfileStat(
    value: Int,
    label: String,
    valueTestTag: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value.toString(),
            style = MochiTheme.textStyles.titleLarge,
            color = MochiTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(valueTestTag),
        )
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

// region Preview

/** 「我的」页:浅色/深色双态预览(设计稿结构:统计卡两列 + 菜单卡)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ProfileContentPreview() {
    AllBusTheme(isDynamicColor = false) {
        ProfileContent(
            state = ProfileUiState(favoriteRouteCount = 3, favoriteStopCount = 2),
            onNavigateToFavorites = {},
            onNavigateToNotificationSettings = {},
            onNavigateToHistory = {},
            onNavigateToSettings = {},
        )
    }
}

// endregion
