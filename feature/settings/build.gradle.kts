plugins {
    id("allbus.android.feature")
    id("allbus.screenshots")
}

android {
    namespace = "io.allbus.feature.settings"
}

dependencies {
    implementation(project(":core:component"))
    implementation(project(":core:alerting"))
    implementation(project(":core:datastore"))
    implementation(libs.androidx.datastore.preferences)
//    implementation(libs.reorderable)
    // 设置分类 + 子页的 SupportingPaneScaffold(版本由 Compose BOM 管理)
    implementation(libs.material3.adaptive)
    implementation(libs.material3.adaptive.layout)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    testImplementation(project(":core:testing"))
    testImplementation(project(":core:database"))
    testImplementation(project(":core:database-testing"))
}
