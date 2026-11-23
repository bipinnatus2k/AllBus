package io.allbus.core.component.list

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.constraintlayout.compose.ConstraintLayout
import androidx.constraintlayout.compose.Dimension
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.theme.MochiTheme

/**
 * 自研列表行(约束布局实现的 M3 ListItem 替代),行结构:
 *
 * ```
 * [leading]  overline(左一)   ……  trailing(右一)        [end]
 *            headline(左二)   ……  secondTrailing(右二)
 *            supporting(左三)  ……  thirdTrailing(右三)
 * ```
 *
 * 液态玻璃语境(docs/liquid-glass-migration.md §四 #5,双轨决策):本组件**保留自研容器不换库组件**
 * (overline/secondTrailing/thirdTrailing/endContent 在 MochiListRow 无对应槽位,尤其 overline);
 * 玻璃语境适配 = 行容器本身零绘制(无底色/描边,天然透明),组卡视觉由调用方的容器负责
 * (玻璃开 = AllBusGlassSurface/MochiListCard,玻璃关 = 分组卡底),文字/图标色读主题槽位即可。
 * 不传 overline 的简单行可由各包按需换 MochiListRow 坐进 MochiListCard。
 *
 * 对齐契约:
 * - 右列与左列**同序行逐行垂直居中配对**(右一↔左一,右二↔左二,右三↔左三);
 *   对应左行缺失时该右槽顺延到上一右槽之下 2dp(首个右槽顶到行顶),防同带叠字;
 * - [leadingContent] 与左列首行同顶,大小由调用方对齐首行行高(如 24dp 图标 ↔ titleMedium);
 *   内部不可纵向锚到首行 —— 左列横锚又锚到 leading,依赖环会把 leading 解成 0 宽;
 * - [endContent](尾缀 icon,如导航箭头)整个行高垂直居中;
 * - 行高由内容决定:16dp 水平 / 10dp 纵向内边距,左列行距 6dp(提醒 chip 32dp 与到站角标
 *   以各自左行带居中时,6dp 行距恰好不交错)。
 *
 * 槽位均可空;空槽零尺寸参与布局(约束引用恒有效),行宽由右槽最宽 start 的 Barrier 收口。
 */
@Composable
fun AppListItem(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    overlineContent: (@Composable () -> Unit)? = null,
    headlineContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    secondTrailingContent: (@Composable () -> Unit)? = null,
    thirdTrailingContent: (@Composable () -> Unit)? = null,
    endContent: (@Composable () -> Unit)? = null,
) {
    val hasLeading = leadingContent != null
    val hasEndContent = endContent != null
    ConstraintLayout(
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .fillMaxWidth(),
    ) {
        val (leadingRef, overlineRef, headlineRef, supportingRef) = createRefs()
        val (trailingRef, secondTrailingRef, thirdTrailingRef, endRef) = createRefs()
        val rightStart = createStartBarrier(trailingRef, secondTrailingRef, thirdTrailingRef)

        // 左列横锚:leading 右缘 16dp 起(无 leading 顶到行首),到右槽最宽 start(Barrier)16dp 止
        constrain(overlineRef, headlineRef, supportingRef) {
            start.linkTo(if (hasLeading) leadingRef.end else parent.start, margin = if (hasLeading) 16.dp else 0.dp)
            end.linkTo(rightStart, margin = 16.dp)
            width = Dimension.fillToConstraints
        }
        // 右列右端锚:有尾缀 icon 时其左缘 16dp 前,否则直接到行尾
        constrain(trailingRef, secondTrailingRef, thirdTrailingRef) {
            end.linkTo(if (hasEndContent) endRef.start else parent.end, margin = if (hasEndContent) 16.dp else 0.dp)
        }
        // 右列逐行配对:对应左行缺失时顺延到上一右槽之下,防同带叠字
        constrain(trailingRef) {
            if (overlineContent != null) {
                top.linkTo(overlineRef.top)
                bottom.linkTo(overlineRef.bottom)
            } else {
                top.linkTo(parent.top)
            }
        }
        constrain(secondTrailingRef) {
            if (headlineContent != null) {
                top.linkTo(headlineRef.top)
                bottom.linkTo(headlineRef.bottom)
            } else {
                top.linkTo(trailingRef.bottom, margin = 2.dp)
            }
        }
        constrain(thirdTrailingRef) {
            if (supportingContent != null) {
                top.linkTo(supportingRef.top)
                bottom.linkTo(supportingRef.bottom)
            } else {
                top.linkTo(secondTrailingRef.bottom, margin = 2.dp)
            }
        }

        // leading:与左列首行同顶(左列首行恒在行顶)
        Box(
            Modifier.constrainAs(leadingRef) {
                start.linkTo(parent.start)
                top.linkTo(parent.top)
            },
        ) {
            leadingContent?.invoke()
        }
        // 左列三行,行距 6dp
        Box(Modifier.constrainAs(overlineRef) { top.linkTo(parent.top) }) { overlineContent?.invoke() }
        Box(Modifier.constrainAs(headlineRef) { top.linkTo(overlineRef.bottom, margin = 6.dp) }) { headlineContent?.invoke() }
        Box(Modifier.constrainAs(supportingRef) { top.linkTo(headlineRef.bottom, margin = 6.dp) }) { supportingContent?.invoke() }

        Box(Modifier.constrainAs(trailingRef) {}) { trailingContent?.invoke() }
        Box(Modifier.constrainAs(secondTrailingRef) {}) { secondTrailingContent?.invoke() }
        Box(Modifier.constrainAs(thirdTrailingRef) {}) { thirdTrailingContent?.invoke() }

        // 尾缀 icon:整行高度垂直居中
        Box(
            Modifier.constrainAs(endRef) {
                end.linkTo(parent.end)
                top.linkTo(parent.top)
                bottom.linkTo(parent.bottom)
            },
        ) {
            endContent?.invoke()
        }
    }
}

// region Preview

/** 满配三对(图标+时刻+箭头)与缺行顺延(站点行:无左一,右一顶到行顶)两态。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AppListItemPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column {
                AppListItem(
                    onClick = {},
                    leadingContent = {
                        MochiIonicon(
                            name = "trail-sign",
                            tint = MochiTheme.colorScheme.primary,
                            size = 24.dp,
                        )
                    },
                    overlineContent = { Text("1路", style = MochiTheme.textStyles.titleMedium) },
                    headlineContent = {
                        Text(
                            "中心站",
                            style = MochiTheme.textStyles.bodySmall.copy(fontWeight = FontWeight.Bold),
                        )
                    },
                    supportingContent = { Text("开往 科技园区", style = MochiTheme.textStyles.labelMedium) },
                    trailingContent = { Text("到站提醒", style = MochiTheme.textStyles.labelSmall) },
                    secondTrailingContent = { Text("3 分钟", style = MochiTheme.textStyles.bodyMedium) },
                    thirdTrailingContent = { Text("06:00 - 22:30", style = MochiTheme.textStyles.labelSmall) },
                    endContent = {
                        MochiIonicon(
                            name = "chevron-forward",
                            tint = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                AppListItem(
                    leadingContent = {
                        MochiIonicon(
                            name = "location",
                            tint = MochiTheme.colorScheme.primary,
                            size = 24.dp,
                        )
                    },
                    headlineContent = { Text("中心站", style = MochiTheme.textStyles.titleSmall) },
                    supportingContent = { Text("站点", style = MochiTheme.textStyles.bodySmall) },
                    trailingContent = { Text("1路 5 分钟", style = MochiTheme.textStyles.bodyMedium) },
                )
            }
        }
    }
}

// endregion
