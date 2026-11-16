plugins {
    id("allbus.android.library")
    alias(libs.plugins.kotlinCompose)
}

android {
    namespace = "io.tennkyoku.component.common"
    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform(libs.compose.bom)
    api(composeBom)
    androidTestImplementation(composeBom)
    api(libs.material3)
    api("androidx.compose.foundation:foundation")
    api(libs.ui)
    api(libs.ui.tooling.preview)
    debugImplementation(libs.ui.tooling)
    androidTestImplementation(libs.ui.test.junit4)
    debugImplementation(libs.ui.test.manifest)
    api("androidx.compose.runtime:runtime-livedata")
    api("androidx.compose.material:material-icons-core")
    api("androidx.compose.material:material-icons-extended")
    api("androidx.compose.material3:material3-window-size-class")
    api("androidx.compose.animation:animation-android")
    api(libs.core.ktx)
    api(libs.androidx.lifecycle.viewmodel.compose)
    api(libs.androidx.lifecycle.runtime.compose)
}
