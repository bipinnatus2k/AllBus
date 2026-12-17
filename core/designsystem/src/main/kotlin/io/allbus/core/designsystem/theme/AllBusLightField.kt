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
import io.allbus.core.model.BackgroundMode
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
 * 氛围强度(0..100) → 光斑整体 alpha 系数(0f..1f),越界按 0..100 截断。
 * 线性映射:0 → 0f、50(默认) → 0.5f、100 → 1f。
 * 强度为 0 时调用方直接画纯页面底色,保证与 [BackgroundMode.OFF] 视觉一致。
 */
internal fun ambienceAlpha(strength: Int): Float = strength.coerceIn(0, 100) / 100f

/**
 * AceBus 背景光场的 Compose 静态版(docs/liquid-glass-migration.md §2.7):
 * 三段 168° 线性底 + 顶部/底部两团底色光晕 + 三团品牌色光斑,颜色随深浅双态切换。
 * 原型的 84-104s 漂移动画不迁移(性能基线:不新增全局无限动画);grain 噪点层不迁移。
 * 必须画在根级 backdrop 来源层的最底部(§3.2.3,AllBusNavHost 根 Box 底部),玻璃才有可折射的背景。
 *
 * 背景模式(v3 外观设置,§3.3 S3/S4):
 * - [BackgroundMode.AUTO]:现有光场(三段底 + 光晕 + 彩色光斑),跟随深浅;
 * - [BackgroundMode.WEATHER]:本轮没有天气数据源(方案 §5.1 R2),先按 [BackgroundMode.AUTO] 呈现;
 *   天气数据源接入后再按天气取色;
 * - [BackgroundMode.NEUTRAL]:中性背景,保留极淡的页面底色光场、不画彩色光斑;
 * - [BackgroundMode.OFF]:不画光场,纯页面底色([LightFieldPalette.bg2])。
 *
 * [ambienceStrength](0..100)只控制彩色光斑的整体 alpha(见 [ambienceAlpha]);为 0 时与
 * [BackgroundMode.OFF] 一致,只画纯页面底色。
 */
@Composable
fun AllBusLightField(
    modifier: Modifier = Modifier.fillMaxSize(),
    backgroundMode: BackgroundMode = BackgroundMode.AUTO,
    ambienceStrength: Int = 50,
) {
    val palette = if (MochiTheme.colorScheme.isDark) LightFieldDark else LightFieldLight
    val blobAlpha = ambienceAlpha(ambienceStrength)
    // 关闭 / 强度为 0:不画光场,只铺纯页面底色。
    val flatOnly = backgroundMode == BackgroundMode.OFF || blobAlpha == 0f
    // 自动与天气(本轮等同自动)画彩色光斑;中性模式只留底色光场。
    val showBlobs = !flatOnly &&
        (backgroundMode == BackgroundMode.AUTO || backgroundMode == BackgroundMode.WEATHER)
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
            val blobBrushes = if (showBlobs) {
                val vmax = maxOf(size.width, size.height)
                listOf(
                    blobBrush(
                        palette.blob1.scaledAlpha(blobAlpha),
                        Offset(vmax * 0.12f, vmax * 0.08f),
                        vmax * 0.26f,
                    ),
                    blobBrush(
                        palette.blob2.scaledAlpha(blobAlpha),
                        Offset(size.width - vmax * 0.10f, size.height * 0.22f + vmax * 0.22f),
                        vmax * 0.22f,
                    ),
                    blobBrush(
                        palette.blob3.scaledAlpha(blobAlpha),
                        Offset(size.width * 0.24f + vmax * 0.15f, size.height + vmax * 0.01f),
                        vmax * 0.15f,
                    ),
                )
            } else {
                emptyList()
            }
            onDrawBehind {
                if (flatOnly) {
                    drawRect(palette.bg2)
                } else {
                    drawRect(baseBrush)
                    drawRect(topWash)
                    drawRect(bottomWash)
                    blobBrushes.forEach { drawRect(it) }
                }
            }
        },
    )
}

/** 按整体系数缩放既有 alpha(保留原型 rgba 的原始透明度比例)。 */
private fun Color.scaledAlpha(factor: Float): Color = copy(alpha = alpha * factor)

/** 光斑软边:中心一段实色后向透明衰减。 */
private fun blobBrush(color: Color, center: Offset, radius: Float): Brush = Brush.radialGradient(
    0f to color,
    0.55f to color,
    1f to color.copy(alpha = 0f),
    center = center,
    radius = radius,
)
