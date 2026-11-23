plugins {
    id("allbus.android.feature")
    id("allbus.screenshots")
}

android {
    namespace = "io.allbus.feature.home"
}

dependencies {
    implementation(project(":core:component"))
    implementation(project(":feature:alert"))
// paging3 核心依赖
    implementation(libs.androidx.paging.runtime.ktx)
// compose 扩展适配
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation("com.revenuecat.purchases:placeholder:1.0.4")
//    implementation(libs.permission.flow.android)
//    // For using in Jetpack Compose
//    implementation(libs.dev.permission.flow.compose)
    // Core (required — provides the base API)
    implementation("com.mohamedrejeb.calf:calf-permissions-core:0.14.0")

// Add only the permissions you need:
    implementation("com.mohamedrejeb.calf:calf-permissions-camera:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-microphone:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-gallery:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-location:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-background-location:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-bluetooth:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-contacts:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-calendar:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-notifications:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-wifi:0.14.0")

    testImplementation(project(":core:testing"))
    testImplementation(project(":core:database-testing"))
    androidTestImplementation(project(":core:testing"))
    androidTestImplementation(project(":core:database-testing"))
}
