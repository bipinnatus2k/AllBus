// 共享 HTTP 栈(Ktor 2.3.13 + OkHttp)
plugins {
    id("allbus.android.library")
}

android {
    namespace = "io.allbus.core.network"
}

dependencies {
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.android)
    implementation(libs.ktor.client.logging)
    implementation(libs.kotlinx.serialization.json)
}
