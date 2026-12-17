// 到站提醒:ArrivalAlertController 规则机 + 自适应节流 + 通知(docs/architecture.md §10)
// 下车提醒(前台 Service 跟踪)与定时通勤推送(WorkManager 一次性排期)同属本模块
plugins {
    id("allbus.android.library")
    alias(libs.plugins.kotlinSerialization)
}

android {
    namespace = "io.allbus.core.alerting"
    testOptions {
        // 调度对账测试用 Robolectric 跑 WorkManager(本机无模拟器),需要合并后的资源与清单
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(libs.androidx.work.runtime.ktx)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.core.ktx)
    // 通勤任务的推送线路列表以 JSON 落库(实体层不建关联表)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":core:testing"))
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.robolectric)
}
