// 数据层:TransitClient 门面 + PollEngine + RealtimeOrchestrator + Registry/Selector + Repository
plugins {
    id("allbus.android.library")
}

android {
    namespace = "io.allbus.core.data"
}

dependencies {
    api(project(":core:backend"))
    implementation(project(":core:database"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(project(":core:testing"))
    testImplementation(platform(libs.koin.bom))
    testImplementation(libs.koin.test)
    testImplementation(libs.koin.test.junit4)
}
