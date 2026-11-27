// DataStore 设置:激活后端/插件启停/每后端配置与密钥/刷新间隔/提醒 armed 状态/城市目录快照
plugins {
    id("allbus.android.library")
    alias(libs.plugins.kotlinSerialization)
}

android {
    namespace = "io.allbus.core.datastore"
}

dependencies {
    implementation(project(":core:backend"))
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":core:testing"))
}
