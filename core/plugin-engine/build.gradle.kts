// QuickJS 插件引擎适配器 + 宿主函数桥(docs/architecture.md §5)
plugins {
    id("allbus.android.library")
}

android {
    namespace = "io.allbus.core.plugin"
}

dependencies {
    api(project(":core:backend"))
    implementation(project(":core:network"))
    implementation(libs.quickjs.kt)
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.ktor.client.mock)
}
