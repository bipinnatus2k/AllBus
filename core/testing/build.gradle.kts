// 测试基建:FakeBackend/FakeClock/builder/fixture 加载(供各模块 JVM 测试与 android 单测复用)
plugins {
    id("allbus.kotlin.jvm")
}

dependencies {
    api(project(":core:model"))
    api(project(":core:backend"))
    api(project(":fixtures"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
    api(libs.turbine)
}
