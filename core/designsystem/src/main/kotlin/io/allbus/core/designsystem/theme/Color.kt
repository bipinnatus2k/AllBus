package io.allbus.core.designsystem.theme

import androidx.compose.ui.graphics.Color

val Blue10 = Color(0xFF000F5E)
val Blue20 = Color(0xFF001E92)
val Blue30 = Color(0xFF002ECC)
val Blue40 = Color(0xFF1546F6)
val Blue80 = Color(0xFFB8C3FF)
val Blue90 = Color(0xFFDDE1FF)

val DarkBlue10 = Color(0xFF00036B)
val DarkBlue20 = Color(0xFF000BA6)
val DarkBlue30 = Color(0xFF1026D3)
val DarkBlue40 = Color(0xFF3648EA)
val DarkBlue80 = Color(0xFFBBC2FF)
val DarkBlue90 = Color(0xFFDEE0FF)

val Yellow10 = Color(0xFF261900)
val Yellow20 = Color(0xFF402D00)
val Yellow30 = Color(0xFF5C4200)
val Yellow40 = Color(0xFF7A5900)
val Yellow80 = Color(0xFFFABD1B)
val Yellow90 = Color(0xFFFFDE9C)

val Red10 = Color(0xFF410001)
val Red20 = Color(0xFF680003)
val Red30 = Color(0xFF930006)
val Red40 = Color(0xFFBA1B1B)
val Red80 = Color(0xFFFFB4A9)
val Red90 = Color(0xFFFFDAD4)

val Grey10 = Color(0xFF191C1D)
val Grey20 = Color(0xFF2D3132)
val Grey80 = Color(0xFFC4C7C7)
val Grey90 = Color(0xFFE0E3E3)
val Grey95 = Color(0xFFEFF1F1)
val Grey99 = Color(0xFFFBFDFD)

val BlueGrey30 = Color(0xFF45464F)
val BlueGrey50 = Color(0xFF767680)
val BlueGrey60 = Color(0xFF90909A)
val BlueGrey80 = Color(0xFFC6C5D0)
val BlueGrey90 = Color(0xFFE2E1EC)

// 线路图(仿 BusLine)专用:选中站强调橙(浅/深色)与路况三色
val Orange40 = Color(0xFFFE771D)
val Orange80 = Color(0xFFFFA963)
val RoadNormal = Color(0xFF00BD00)
val RoadBusy = Color(0xFFFFAC00)
val RoadBlock = Color(0xFFF41C0D)

// ===== AceBus 原型(原型/AceBus.html)液态玻璃主题令牌 =====
// 光场三段底与 ink(浅色 html:50-57,深色 :85-90);--ink-2 为 rgba 等价不透明色
val LightBg1 = Color(0xFFD9E5FF)
val LightPage = Color(0xFFF1F5FF)
val LightBg3 = Color(0xFFE7EEFF)
val LightInk = Color(0xFF0B1330)
val LightInkVariant = Color(0xFF50576E)
val DarkBg1 = Color(0xFF040926)
val DarkPage = Color(0xFF0A1440)
val DarkBg3 = Color(0xFF071034)
val DarkInk = Color(0xFFEDF0FF)
val DarkInkVariant = Color(0xFFA0A5BE)

// 分组卡底:原型 --inner-bg 的等价不透明色(浅 .38 白 html:69、深 .06 白 :102),
// 向页面底/光场两端各取一档构成 Mochi surfaceContainer 槽位的单调层级
val LightCard = Color(0xFFF6F9FF)
val LightCardLow = Color(0xFFF4F8FF)
val DarkCard = Color(0xFF19224B)
val DarkGroupLow = Color(0xFF111B47)
val DarkGroupHigh = Color(0xFF1F2A57)
val DarkGroupHighest = Color(0xFF273361)

// 非玻璃描边:原型 --glass-brd 家族。浅色 .72 白在浅色卡底上是高光描边、当分隔线不可见,
// 这里取 ink 系等价色保证玻璃关时仍完整可用(§七.2);深色 .16 白等价(#313A5F)按原型值
val LightOutline = Color(0xFF8C92A4)
val LightOutlineVariant = Color(0xFFB0B4C1)
val DarkOutline = Color(0xFF545B79)
val DarkOutlineVariant = Color(0xFF313A5F)

// 光场光斑(blob)颜色:浅色 html:52-54、深色 :86-88,带原型 rgba 的 alpha
val LightBlob1 = Color(0x421546F6)
val LightBlob2 = Color(0x2E002ECC)
val LightBlob3 = Color(0x33FABD1B)
val DarkBlob1 = Color(0x6B1546F6)
val DarkBlob2 = Color(0x426684FF)
val DarkBlob3 = Color(0x29FABD1B)
