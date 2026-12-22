plugins {
    id("allbus.android.feature")
}

android {
    namespace = "io.allbus.feature.map"
}

dependencies {
    // MapWebView 用 Compose AndroidView 包装 WebView;Leaflet 1.9.4 走 assets,不引 Gradle 地图库。
    implementation(libs.kotlinx.serialization.json)
    // 地图屏复用详情域已对齐的纯图标底栏、发车时刻表与提醒配置弹层。
    implementation(project(":feature:routedetail"))
    testImplementation(project(":core:testing"))
}
