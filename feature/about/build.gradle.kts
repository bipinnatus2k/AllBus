plugins {
    id("allbus.android.feature")
    id("allbus.screenshots")
}

android {
    namespace = "io.allbus.feature.about"
}

dependencies {
    // 开源库清单由 :app 的 aboutlibraries 插件生成 res/raw/aboutlibraries.json;
    // 这里只用 core 读取,UI 用 Material3 自绘(compose 版仍依赖 Material2)。
    implementation(libs.aboutlibraries.core)
    implementation(project(":core:component"))
    implementation(libs.accompanist.drawablepainter)
}
