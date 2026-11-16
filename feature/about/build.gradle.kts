plugins {
    id("allbus.android.feature")
    id("com.mikepenz.aboutlibraries.plugin")
}

android {
    namespace = "io.allbus.feature.about"
}

dependencies {
    implementation(libs.aboutlibraries.core)
    implementation(libs.aboutlibraries.compose)
}
