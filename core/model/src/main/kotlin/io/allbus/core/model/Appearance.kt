package io.allbus.core.model

/**
 * 外观设置页的「背景模式」(docs/v3-design-alignment-plan.md §3.3 S3/S4):
 * 自动 / 天气 / 中性 / 关闭。
 *
 * 放在 `core:model` 而不是 `core:datastore`:这是界面与主题层都要引用的领域枚举,
 * 且 `core:model` 零依赖、被所有层依赖;存储模块只负责按 [raw] 落盘,不把展示概念
 * 绑进持久化层,避免 designsystem/feature 为了一个枚举去依赖 DataStore。
 */
enum class BackgroundMode(val raw: String) {
    AUTO("auto"),
    WEATHER("weather"),
    NEUTRAL("neutral"),
    OFF("off"),
    ;

    companion object {
        /** 未知/旧值(存储损坏或未来新增值)回退 [AUTO],不让外观设置页崩溃。 */
        fun fromRaw(raw: String?): BackgroundMode = entries.firstOrNull { it.raw == raw } ?: AUTO
    }
}

/** 主题色(设计稿五个色块的图层名:Blue / Green / Orange / Purple / Pink)。 */
enum class ThemeColor(val raw: String) {
    BLUE("blue"),
    GREEN("green"),
    ORANGE("orange"),
    PURPLE("purple"),
    PINK("pink"),
    ;

    companion object {
        /** 未知/旧值回退 [BLUE](默认主题色)。 */
        fun fromRaw(raw: String?): ThemeColor = entries.firstOrNull { it.raw == raw } ?: BLUE
    }
}
