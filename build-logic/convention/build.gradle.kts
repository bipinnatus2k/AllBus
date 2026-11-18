plugins {
    `kotlin-dsl`
}

// implementation(而非 compileOnly):约定插件编译与运行都需要这些插件的类型与运行时。
dependencies {
    implementation(libs.android.gradlePlugin)
    implementation(libs.kotlin.gradlePlugin)
    implementation(libs.compose.gradlePlugin)
    implementation(libs.kotlin.serialization.gradlePlugin)
    implementation(libs.ksp.gradlePlugin)
    // 静态分析约定插件(allbus.quality)的运行时
    implementation(libs.detekt.gradlePlugin)
    implementation(libs.ktlint.gradlePlugin)
    // 截图测试约定插件(allbus.screenshots)的运行时:paparazzi / roborazzi / preview 截图
    implementation(libs.paparazzi.gradlePlugin)
    implementation(libs.roborazzi.gradlePlugin)
    implementation(libs.screenshot.gradlePlugin)
}

// 类实现约定插件(NiA 风格):预编译脚本插件无法使用 version catalog 访问器,故弃用。
gradlePlugin {
    plugins {
        register("allbus.kotlin.jvm") {
            id = "allbus.kotlin.jvm"
            implementationClass = "io.allbus.buildlogic.KotlinJvmConventionPlugin"
        }
        register("allbus.android.library") {
            id = "allbus.android.library"
            implementationClass = "io.allbus.buildlogic.AndroidLibraryConventionPlugin"
        }
        register("allbus.android.feature") {
            id = "allbus.android.feature"
            implementationClass = "io.allbus.buildlogic.AndroidFeatureConventionPlugin"
        }
        register("allbus.quality") {
            id = "allbus.quality"
            implementationClass = "io.allbus.buildlogic.QualityConventionPlugin"
        }
        register("allbus.screenshots") {
            id = "allbus.screenshots"
            implementationClass = "io.allbus.buildlogic.ScreenshotTestingConventionPlugin"
        }
    }
}
