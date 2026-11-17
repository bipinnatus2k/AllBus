plugins {
    id("allbus.android.feature")
}

android {
    namespace = "io.allbus.feature.settings"
}

dependencies {
    implementation(project(":core:component"))
    implementation(project(":core:alerting"))
    implementation(project(":core:database"))
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    testImplementation(project(":core:testing"))
    testImplementation(project(":core:database"))
}
