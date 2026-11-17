plugins {
    id("allbus.android.feature")
}

android {
    namespace = "io.allbus.feature.notices"
}

dependencies {
    implementation(project(":core:component"))
    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)
    testImplementation(project(":core:testing"))
}
