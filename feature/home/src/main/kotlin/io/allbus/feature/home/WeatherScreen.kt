package io.allbus.feature.home

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.navigation.mochiNavSharedElement
import ui.feice.mochi.theme.MochiTheme

/** 天气全屏页占位的 7 日趋势行数。 */
private const val WEATHER_FORECAST_DAYS = 7

/**
 * 全屏天气页(方案 §5.1 R2:界面先行、数据源另议):
 * 标题「天气」+ 当前天气占位卡 + 「7 日趋势」占位行 + 「生活指数」占位行。
 * 本轮没有天气数据源,全部为降级占位,不伪造温度;天气卡通过 Mochi 来源转场展开。
 */
@Composable
fun WeatherScreen(
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onNavigateUp)
    AppScaffold(
        modifier = modifier.fillMaxSize(),
        title = stringResource(R.string.home_weather_title),
        navigationIcon = {
            MochiBarIconButton(onClick = onNavigateUp) {
                MochiIonicon(
                    name = "arrow-back",
                    contentDescription = stringResource(R.string.home_detail_back),
                )
            }
        },
    ) {
        WeatherContent(modifier = Modifier.fillMaxSize().testTag("weather/content"))
    }
}

@Composable
internal fun WeatherContent(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        WeatherCurrentPlaceholder()
        WeatherForecastPlaceholder()
        WeatherIndicesPlaceholder()
    }
}

@Composable
private fun WeatherCurrentPlaceholder() {
    MochiGlassSurface(
        material = MochiTheme.materials.bar,
        backdrop = LocalMochiBackdrop.current,
        cornerRadius = 28.dp,
        modifier = Modifier.fillMaxWidth().testTag("weather/current"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.home_weather_temp_placeholder),
                    style = MochiTheme.textStyles.largeTitle.copy(fontSize = 64.sp, fontWeight = FontWeight.Bold),
                    color = MochiTheme.colorScheme.onSurface,
                    modifier = Modifier.mochiNavSharedElement(
                        key = WEATHER_TEMP_SHARED_KEY,
                        contentScale = ContentScale.Fit,
                    ),
                )
                Text(
                    text = stringResource(R.string.home_weather_condition_unavailable),
                    style = MochiTheme.textStyles.subhead,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            MochiIonicon(
                name = "partly-sunny",
                tint = MochiTheme.colorScheme.primary,
                modifier = Modifier.size(92.dp).mochiNavSharedElement(
                    key = WEATHER_ICON_SHARED_KEY,
                    contentScale = ContentScale.Fit,
                ),
            )
        }
    }
}

@Composable
private fun WeatherForecastPlaceholder() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WeatherSectionHeader(text = stringResource(R.string.home_weather_forecast_7d))
        MochiListCard(Modifier.fillMaxWidth().testTag("weather/forecast")) {
            repeat(WEATHER_FORECAST_DAYS) { index ->
                MochiListRow(
                    title = stringResource(R.string.home_weather_day_placeholder, index + 1),
                    value = stringResource(R.string.home_weather_temp_placeholder),
                    subtitle = stringResource(R.string.home_weather_placeholder_dash),
                )
            }
        }
    }
}

@Composable
private fun WeatherIndicesPlaceholder() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WeatherSectionHeader(text = stringResource(R.string.home_weather_indices_title))
        MochiListCard(Modifier.fillMaxWidth().testTag("weather/indices")) {
            WeatherIndexRow(stringResource(R.string.home_weather_index_dressing))
            WeatherIndexRow(stringResource(R.string.home_weather_index_car_wash))
            WeatherIndexRow(stringResource(R.string.home_weather_index_sport))
        }
    }
}

@Composable
private fun WeatherIndexRow(title: String) {
    MochiListRow(
        title = title,
        value = stringResource(R.string.home_weather_placeholder_dash),
    )
}

@Composable
private fun WeatherSectionHeader(text: String) {
    Text(
        text = text,
        style = MochiTheme.textStyles.navTitle.copy(fontWeight = FontWeight.SemiBold),
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

// region Preview

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WeatherScreenPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            WeatherContent()
        }
    }
}

// endregion
