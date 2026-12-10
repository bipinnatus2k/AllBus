// 测试基建:FakeBackend/FakeClock/testClient 等(供各模块 JVM 测试与 android 单测复用)。
// Android library(而非纯 JVM):testClient 需要引用 core:data 的 TransitClient,
// 纯 JVM 模块无法消费 Android library 的 debug/release variants。
plugins {
    id("allbus.android.library")
}

android {
    namespace = "io.allbus.core.testing"
}

dependencies {
    api(project(":core:model"))
    api(project(":core:backend"))
    api(project(":core:data"))
    api(project(":fixtures"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
    api(libs.turbine)
}
