// 到站提醒:ArrivalAlertController 规则机 + 自适应节流 + 通知(docs/architecture.md §10)
plugins {
    id("allbus.android.library")
}

android {
    namespace = "io.allbus.core.alerting"
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(libs.androidx.work.runtime.ktx)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation("androidx.core:core-ktx:1.19.1")
    testImplementation(libs.androidx.work.testing)
}
