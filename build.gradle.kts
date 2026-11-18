// 对齐参照工程(android_packages_apps_Messaging)的工具链:AGP 9.4.1 / Kotlin 2.4.20。
// AGP 9 起 Android 模块内置 Kotlin(不再单独应用 kotlin-android 插件),
// Compose 编译器为独立插件 kotlin.plugin.compose。
// 各插件以 apply(false) 声明:供 build-logic 约定插件在子工程按 id 解析提供运行时 classpath。
plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.kotlinAndroid) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinCompose) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.aboutLib) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.paparazzi) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.screenshot) apply false
}
