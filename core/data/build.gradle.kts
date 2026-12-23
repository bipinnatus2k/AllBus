// 数据层:TransitClient 门面 + PollEngine + RealtimeOrchestrator + Registry/Selector + Repository
plugins {
    id("allbus.android.library")
    alias(libs.plugins.kotlinSerialization)
}

android {
    namespace = "io.allbus.core.data"
}

dependencies {
    api(project(":core:backend"))
    implementation(project(":core:database"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(project(":core:testing"))
    testImplementation(project(":core:database-testing"))
}
