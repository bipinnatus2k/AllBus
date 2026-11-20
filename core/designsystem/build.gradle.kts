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
    api(libs.material3)
    api(libs.ui)
    api(libs.ui.tooling.preview)
    debugImplementation(libs.ui.tooling)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // 横向线路图(StopTimeline)的公交/地铁/定位矢量图标
    implementation(libs.material.icons.extended)
}
