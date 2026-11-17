plugins {
    id("allbus.android.feature")
}

android {
    namespace = "io.allbus.feature.home"
}

dependencies {
    implementation(project(":core:component"))
    testImplementation(project(":core:database"))
}
