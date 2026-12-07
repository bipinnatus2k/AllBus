// 后端运行时:发现插件、协商、装载、选城,把协作件接成 TransitClient 的唯一归属。
// 两个组合根(app/widget)只传数据(清单/设置/目录/HTTP),不传接线。
plugins {
    id("allbus.android.library")
}

android {
    namespace = "io.allbus.core.runtime"
}

dependencies {
    api(project(":core:data"))
    implementation(project(":core:backend"))
    implementation(project(":core:plugin-engine"))
    implementation(project(":core:datastore"))
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    testImplementation(project(":core:testing"))
    testImplementation(project(":core:database-testing"))
    testImplementation(libs.androidx.datastore.preferences)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlinx.serialization.json)
}
