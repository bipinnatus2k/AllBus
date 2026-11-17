plugins {
    id("allbus.android.feature")
}

android {
    namespace = "io.allbus.feature.home"
}

dependencies {
    testImplementation(project(":core:database"))
}
