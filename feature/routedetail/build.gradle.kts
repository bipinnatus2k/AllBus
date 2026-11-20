plugins {
    id("allbus.android.feature")
    id("allbus.screenshots")
}

android {
    namespace = "io.allbus.feature.routedetail"
}

dependencies {
    implementation(project(":core:component"))
    implementation(project(":feature:alert"))
    implementation(libs.material.icons.extended)
    testImplementation(project(":core:testing"))
    testImplementation(project(":core:database-testing"))
    androidTestImplementation(project(":core:testing"))
    androidTestImplementation(project(":core:database"))
}
