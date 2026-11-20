plugins {
    id("allbus.android.feature")
    id("allbus.screenshots")
}

android {
    namespace = "io.allbus.feature.search"
}

dependencies {
    implementation(project(":core:component"))
    implementation(libs.androidx.constraintlayout.compose)
    implementation(libs.material.icons.extended)
    testImplementation(project(":core:testing"))
    testImplementation(project(":core:database-testing"))
    androidTestImplementation(project(":core:testing"))
    androidTestImplementation(project(":core:database"))
}
