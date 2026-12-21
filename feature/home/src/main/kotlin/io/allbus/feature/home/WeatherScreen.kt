package io.allbus.feature.home

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.allbus.core.designsystem.theme.AllBusTheme
import java.time.DayOfWeek
import java.time.LocalDate
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.mochiNavSharedElement
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

private const val WEATHER_FORECAST_DAYS = 7

private val WeatherLightGradient = listOf(Color(0xFFB8DBFF), Color(0xFFE6FAF2))
private val WeatherDarkGradient = listOf(Color(0xFF10243D), Color(0xFF0E2B26))

/**
 * 全屏天气页(v3 设计稿「天气 / 全屏展开」):
 * 天气渐变底 + 定位行 + 72sp 主温度/状况/最高最低 + 未来 7 天占位曲线区 + 7 日选择条
 * + 生活指数 2×3 卡片 + 底部收起按钮。无天气数据源,数值全部诚实降级为占位(R2)。
 * 温度文本与首页天气卡共享 [WEATHER_TEMP_SHARED_KEY] 完成一镜到底。
 */
@Composable
fun WeatherScreen(
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onNavigateUp)
    WeatherContent(
        modifier = modifier.fillMaxSize().testTag("weather/content"),
        onClose = onNavigateUp,
    )
}

@Composable
internal fun WeatherContent(
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    locationLabel: String? = null,
) {
    val isDark = MochiTheme.colorScheme.isDark
    val gradient = if (isDark) WeatherDarkGradient else WeatherLightGradient
    val location = locationLabel?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.home_location_unknown)
    val temperature = stringResource(R.string.home_weather_temp_placeholder)
    val condition = stringResource(R.string.home_weather_condition_unavailable)
    val highLow = stringResource(R.string.home_weather_high_low, temperature, temperature)
    val dash = stringResource(R.string.home_weather_placeholder_dash)
    val indexLabels = listOf(
        stringResource(R.string.home_weather_index_dressing),
        stringResource(R.string.home_weather_index_umbrella),
        stringResource(R.string.home_weather_index_car_wash),
        stringResource(R.string.home_weather_index_sport),
        stringResource(R.string.home_weather_index_cold),
        stringResource(R.string.home_weather_index_uv),
    )
    val contentColor = MochiTheme.colorScheme.onSurface
    val secondaryColor = MochiTheme.colorScheme.onSurfaceVariant
    val cardColor = if (isDark) {
        MochiTheme.colorScheme.surfaceContainer
    } else {
        Color.White.copy(alpha = 0.94f)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(gradient))
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(
                text = location,
                style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium),
                color = contentColor,
                modifier = Modifier.testTag("weather/location"),
            )
            WeatherHero(
                temperature = temperature,
                condition = condition,
                highLow = highLow,
                contentColor = contentColor,
                secondaryColor = secondaryColor,
            )
            WeatherDivider()
            WeatherWeekHeader(contentColor = contentColor, secondaryColor = secondaryColor)
            WeatherForecastPlot(
                dash = dash,
                secondaryColor = secondaryColor,
            )
            WeatherWeekDays(
                selectedColor = MochiTheme.colorScheme.primary,
                secondaryColor = secondaryColor,
            )
            WeatherDivider()
            WeatherMetrics(
                labels = indexLabels,
                value = dash,
                cardColor = cardColor,
                contentColor = contentColor,
                secondaryColor = secondaryColor,
            )
        }
        if (onClose != null) {
            MochiIconButton(
                onClick = onClose,
                style = MochiButtonStyle.Tonal,
                size = 32.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp)
                    .testTag("weather/close"),
            ) {
                MochiIonicon(
                    name = "chevron-down",
                    contentDescription = stringResource(R.string.home_weather_close),
                    size = 18.dp,
                )
            }
        }
    }
}

@Composable
private fun WeatherHero(
    temperature: String,
    condition: String,
    highLow: String,
    contentColor: Color,
    secondaryColor: Color,
) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag("weather/current"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = temperature,
            style = MochiTheme.textStyles.largeTitle.copy(
                fontSize = 72.sp,
                lineHeight = 76.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.mochiNavSharedElement(
                key = WEATHER_TEMP_SHARED_KEY,
                contentScale = ContentScale.Fit,
            ),
        )
        Text(
            text = condition,
            style = MochiTheme.textStyles.navTitle,
            color = contentColor,
            maxLines = 1,
        )
        Text(
            text = highLow,
            style = MochiTheme.textStyles.footnote,
            color = secondaryColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun WeatherDivider() {
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MochiTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
    )
}

@Composable
private fun WeatherWeekHeader(
    contentColor: Color,
    secondaryColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.home_weather_forecast_7d),
            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WeatherLegend(
                label = stringResource(R.string.home_weather_legend_high),
                dotColor = MochiTheme.colorScheme.primary,
                color = secondaryColor,
            )
            WeatherLegend(
                label = stringResource(R.string.home_weather_legend_low),
                dotColor = MochiTheme.colorScheme.tertiary,
                color = secondaryColor,
            )
        }
    }
}

@Composable
private fun WeatherLegend(
    label: String,
    dotColor: Color,
    color: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
        Text(
            text = label,
            style = MochiTheme.textStyles.labelSmall,
            color = color,
        )
    }
}

/** 7 日走势占位区:无数据源时只排 7 列最高/最低占位,不伪造曲线与温度。 */
@Composable
private fun WeatherForecastPlot(
    dash: String,
    secondaryColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .testTag("weather/forecast"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(WEATHER_FORECAST_DAYS) {
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = dash,
                    style = MochiTheme.textStyles.labelSmall,
                    color = secondaryColor,
                )
                Text(
                    text = dash,
                    style = MochiTheme.textStyles.labelSmall,
                    color = secondaryColor,
                )
            }
        }
    }
}

@Composable
private fun WeatherWeekDays(
    selectedColor: Color,
    secondaryColor: Color,
) {
    val today = LocalDate.now()
    val todayLabel = stringResource(R.string.home_weather_today)
    val weekdayLabels = listOf(
        stringResource(R.string.home_weather_weekday_mon),
        stringResource(R.string.home_weather_weekday_tue),
        stringResource(R.string.home_weather_weekday_wed),
        stringResource(R.string.home_weather_weekday_thu),
        stringResource(R.string.home_weather_weekday_fri),
        stringResource(R.string.home_weather_weekday_sat),
        stringResource(R.string.home_weather_weekday_sun),
    )
    val days = List(WEATHER_FORECAST_DAYS) { offset ->
        val date = today.plusDays(offset.toLong())
        if (offset == 0) todayLabel else weekdayLabels[date.dayOfWeek.weekdayIndex()]
    }
    var selectedDay by rememberSaveable { mutableIntStateOf(0) }
    val pillShape = remember { MochiRoundedRectangle(10.dp) }

    Row(
        modifier = Modifier.fillMaxWidth().testTag("weather/days"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        days.forEachIndexed { index, label ->
            val selected = index == selectedDay
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(pillShape)
                    .background(if (selected) selectedColor.copy(alpha = 0.12f) else Color.Transparent)
                    .clickable { selectedDay = index },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MochiTheme.textStyles.labelSmall.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                    ),
                    color = if (selected) selectedColor else secondaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun DayOfWeek.weekdayIndex(): Int = (value - 1).coerceIn(0, 6)

@Composable
private fun WeatherMetrics(
    labels: List<String>,
    value: String,
    cardColor: Color,
    contentColor: Color,
    secondaryColor: Color,
) {
    val shape = remember { MochiRoundedRectangle(14.dp) }
    Column(
        modifier = Modifier.fillMaxWidth().testTag("weather/indices"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.chunked(3).forEach { rowLabels ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowLabels.forEach { label ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(64.dp)
                            .clip(shape)
                            .background(cardColor)
                            .padding(start = 4.dp, top = 12.dp, end = 4.dp, bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = label,
                            style = MochiTheme.textStyles.labelSmall,
                            color = secondaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = value,
                            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

// region Preview

@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WeatherScreenPreview() {
    AllBusTheme(isDynamicColor = false) {
        WeatherContent(onClose = {}, locationLabel = "深圳 南山区科技园")
    }
}

// endregion
