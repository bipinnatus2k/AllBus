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
    implementation(libs.material.icons.extended)
// paging3 核心依赖
    implementation(libs.androidx.paging.runtime.ktx)
// compose 扩展适配
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    // If you're using Material 3, use compose-placeholder-material3
    implementation("com.revenuecat.purchases:placeholder:1.0.4")
    implementation(libs.permission.flow.android)
    // For using in Jetpack Compose
    implementation(libs.dev.permission.flow.compose)
    testImplementation(project(":core:testing"))
    testImplementation(project(":core:database-testing"))
    androidTestImplementation(project(":core:testing"))
    androidTestImplementation(project(":core:database-testing"))
}
