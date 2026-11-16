package io.allbus.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 江州公交主题:以「线路绿 + 到站琥珀」为语义色(实时=琥珀,品牌=绿)
private val BrandGreen = Color(0xFF1B7F5C)
private val BrandGreenDark = Color(0xFF63D9A5)
private val Amber = Color(0xFFB26A00)
private val AmberDark = Color(0xFFFFB95C)

private val LightColors = lightColorScheme(
    primary = BrandGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA9F2CF),
    onPrimaryContainer = Color(0xFF002817),
    secondary = Amber,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDDB3),
    onSecondaryContainer = Color(0xFF2A1700),
    surface = Color(0xFFF8FAF6),
    onSurface = Color(0xFF181D1A),
    surfaceVariant = Color(0xFFDBE5DD),
    onSurfaceVariant = Color(0xFF404943),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = BrandGreenDark,
    onPrimary = Color(0xFF003823),
    primaryContainer = Color(0xFF005234),
    onPrimaryContainer = Color(0xFFA9F2CF),
    secondary = AmberDark,
    onSecondary = Color(0xFF432C00),
    secondaryContainer = Color(0xFF613F00),
    onSecondaryContainer = Color(0xFFFFDDB3),
    surface = Color(0xFF101412),
    onSurface = Color(0xFFDDE4DE),
    surfaceVariant = Color(0xFF404943),
    onSurfaceVariant = Color(0xFFBFC9C1),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

@Composable
fun AllBusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false, // 动态色与语义色冲突,默认关闭
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AllBusTypography,
        content = content,
    )
}
