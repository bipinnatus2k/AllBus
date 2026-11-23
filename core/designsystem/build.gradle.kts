// 设计系统:M3 主题 + 语义组件(ArrivalBadge/DirectionSwitcher/StopTimeline/…)
plugins {
    id("allbus.android.library")
    alias(libs.plugins.kotlinCompose)
    id("allbus.screenshots")
}

android {
    namespace = "io.allbus.core.designsystem"
    buildFeatures {
        compose = true
    }
}

dependencies {
    api(project(":core:model"))
    api(platform(libs.compose.bom))
    api(libs.ui)
    api(libs.ui.tooling.preview)
    // 液态玻璃主题栈与玻璃组件的地基(docs/liquid-glass-migration.md §1.2):api 传递给 8 个 feature,
    // feature build 文件一律不改。mochi-ios 按规范不引入(保持自有品牌配色)。
    api(libs.mochi.compose)
    api(libs.mochi.icons)
    debugImplementation(libs.ui.tooling)
    implementation(libs.androidx.lifecycle.runtime.compose)
}
