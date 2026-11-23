package io.allbus.core.designsystem.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import ui.feice.mochi.theme.MochiTheme

/** AceBus 光场一档的取色(浅色 原型/AceBus.html:50-54,深色 :85-88)。 */
@Immutable
private data class LightFieldPalette(
    val bg1: Color,
    val bg2: Color,
    val bg3: Color,
    val blob1: Color,
    val blob2: Color,
    val blob3: Color,
)

private val LightFieldLight = LightFieldPalette(
    bg1 = LightBg1,
    bg2 = LightPage,
    bg3 = LightBg3,
    blob1 = LightBlob1,
    blob2 = LightBlob2,
    blob3 = LightBlob3,
)

private val LightFieldDark = LightFieldPalette(
    bg1 = DarkBg1,
    bg2 = DarkPage,
    bg3 = DarkBg3,
    blob1 = DarkBlob1,
    blob2 = DarkBlob2,
    blob3 = DarkBlob3,
)

/**
 * AceBus 背景光场的 Compose 静态版(docs/liquid-glass-migration.md §2.7):
 * 三段 168° 线性底 + 顶部/底部两团底色光晕 + 三团品牌色光斑,颜色随深浅双态切换。
 * 原型的 84-104s 漂移动画不迁移(性能基线:不新增全局无限动画);grain 噪点层不迁移。
 * 必须画在根级 backdrop 来源层的最底部(§3.2.3,AllBusNavHost 根 Box 底部),玻璃才有可折射的背景。
 */
@Composable
fun AllBusLightField(modifier: Modifier = Modifier.fillMaxSize()) {
    val palette = if (MochiTheme.colorScheme.isDark) LightFieldDark else LightFieldLight
    Box(
        modifier = modifier.drawWithCache {
            // 原型 .scene:linear-gradient(168deg,bg-1 0%,bg-2 52%,bg-3 100%)
            // 168° 方向向量(sin168°≈0.208, -cos168°≈0.978,屏幕坐标向下偏右)
            val dirX = 0.2079f
            val dirY = 0.9781f
            val center = Offset(size.width / 2f, size.height / 2f)
            val halfLen = (size.width * dirX + size.height * dirY) / 2f
            val baseBrush = Brush.linearGradient(
                0f to palette.bg1,
                0.52f to palette.bg2,
                1f to palette.bg3,
                start = center - Offset(dirX, dirY) * halfLen,
                end = center + Offset(dirX, dirY) * halfLen,
            )
            // 原型 radial-gradient(120% 90% at 80% -10%,bg-1 → transparent 60%)
            val topWash = Brush.radialGradient(
                0f to palette.bg1,
                0.6f to palette.bg1.copy(alpha = 0f),
                center = Offset(size.width * 0.8f, -size.height * 0.1f),
                radius = size.width * 1.2f,
            )
            // 原型 radial-gradient(110% 80% at 8% 108%,bg-3 → transparent 55%)
            val bottomWash = Brush.radialGradient(
                0f to palette.bg3,
                0.55f to palette.bg3.copy(alpha = 0f),
                center = Offset(size.width * 0.08f, size.height * 1.08f),
                radius = size.width * 1.1f,
            )
            // 三团光斑(blob)取原型静态位置/半径(vmax=视口长边 1%,CSS blur 以径向渐变软边近似):
            // blob-1 52vmax 左上(-14vmax,-18vmax)、blob-2 44vmax 右中(top 22vh)、blob-3 30vmax 底部(left 24vw)
            val vmax = maxOf(size.width, size.height)
            val blob1Brush = blobBrush(palette.blob1, Offset(vmax * 0.12f, vmax * 0.08f), vmax * 0.26f)
            val blob2Brush = blobBrush(
                palette.blob2,
                Offset(size.width - vmax * 0.10f, size.height * 0.22f + vmax * 0.22f),
                vmax * 0.22f,
            )
            val blob3Brush = blobBrush(
                palette.blob3,
                Offset(size.width * 0.24f + vmax * 0.15f, size.height + vmax * 0.01f),
                vmax * 0.15f,
            )
            onDrawBehind {
                drawRect(baseBrush)
                drawRect(topWash)
                drawRect(bottomWash)
                drawRect(blob1Brush)
                drawRect(blob2Brush)
                drawRect(blob3Brush)
            }
        },
    )
}

/** 光斑软边:中心一段实色后向透明衰减。 */
private fun blobBrush(color: Color, center: Offset, radius: Float): Brush = Brush.radialGradient(
    0f to color,
    0.55f to color,
    1f to color.copy(alpha = 0f),
    center = center,
    radius = radius,
)
