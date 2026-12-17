plugins {
    id("allbus.android.feature")
}

android {
    namespace = "io.allbus.feature.map"
}

dependencies {
    // MapWebView 用 Compose AndroidView 包装 WebView;Leaflet 1.9.4 走 assets,不引 Gradle 地图库。
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":core:testing"))
}
