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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val ProfileSpacing = 12.dp

/**
 * 「我的」页(v3 设计稿「我的」,方案 §0 Q4 / §3.3 S1):
 * 页内不设大标题(设计稿统计卡直接贴在状态栏下方);
 * 统计卡(关注线路 / 关注站点,第三列「出行次数」按 S1 删除);
 * 主菜单卡(我的关注 / 通勤与提醒 / 历史行程) + 次菜单卡(设置,「常用地点」已删)。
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
    CompositionLocalProvider(LocalMochiListItemSpacing provides ProfileSpacing) {
        LazyColumn(
            modifier = modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 20.dp,
                end = 16.dp,
                bottom = MochiTabScaffoldDefaults.contentBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(ProfileSpacing),
        ) {
            item(key = "stats") {
                ProfileStatsCard(state)
            }
            mochiListSection(key = "profile-main") {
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
            }
            mochiListSection(key = "profile-secondary") {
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

/** 统计卡:关注线路 / 关注站点两列(数字 22 粗体、标签 11 常规,与设计稿一致)。 */
@Composable
private fun ProfileStatsCard(
    state: ProfileUiState,
    modifier: Modifier = Modifier,
) {
    val shape = remember { MochiRoundedRectangle(20.dp) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MochiDefaults.groupedContainer())
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .testTag("profile/stats"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProfileStat(
            value = state.favoriteRouteCount,
            label = stringResource(R.string.profile_stat_routes),
            valueTestTag = "profile/stat/routes/value",
            modifier = Modifier.weight(1f).testTag("profile/stat/routes"),
        )
        ProfileStat(
            value = state.favoriteStopCount,
            label = stringResource(R.string.profile_stat_stops),
            valueTestTag = "profile/stat/stops/value",
            modifier = Modifier.weight(1f).testTag("profile/stat/stops"),
        )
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
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value.toString(),
            style = MochiTheme.textStyles.titleLarge.copy(
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = MochiTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(valueTestTag),
        )
        Text(
            text = label,
            style = MochiTheme.textStyles.labelSmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// region Preview

/** 「我的」页整屏:浅色/深色双态预览(统计卡两列 + 主/次菜单卡)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ProfileContentPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            ProfileContent(
                state = ProfileUiState(favoriteRouteCount = 3, favoriteStopCount = 2),
                onNavigateToFavorites = {},
                onNavigateToNotificationSettings = {},
                onNavigateToHistory = {},
                onNavigateToSettings = {},
            )
        }
    }
}

// endregion
