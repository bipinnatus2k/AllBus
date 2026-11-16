plugins {
    id("allbus.android.library")
    alias(libs.plugins.kotlinCompose)
}

android {
    namespace = "io.tennkyoku.component.animationNumber"
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":component:common"))
}
