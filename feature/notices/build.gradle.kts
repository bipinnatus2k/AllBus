plugins {
    id("allbus.android.feature")
    id("allbus.screenshots")
}

android {
    namespace = "io.allbus.feature.notices"
}

dependencies {
    implementation(project(":core:component"))
    implementation(project(":core:datastore"))
    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)
    testImplementation(project(":core:testing"))
    testImplementation(libs.androidx.datastore.preferences)
}
