plugins {
    id("allbus.android.library")
    alias(libs.plugins.kotlinCompose)
}

android {
    namespace = "io.tennkyoku.component.steps"
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":component:annotatedtext"))
    implementation(project(":component:common"))
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.constraintlayout.compose)
}
