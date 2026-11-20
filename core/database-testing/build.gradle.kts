// 测试基建:Room DAO 的内存 Fake(供各模块 JVM 单测复用;core:testing 为纯 JVM 模块,无法依赖 Android 库,故独立成模块)
plugins {
    id("allbus.android.library")
}

android {
    namespace = "io.allbus.core.database.testing"
}

dependencies {
    api(project(":core:database"))
    api(libs.kotlinx.coroutines.core)
}
