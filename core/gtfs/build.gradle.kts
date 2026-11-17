// GTFS/GTFS-RT 原生解析与映射纯核心(docs/gtfs-native.md §7):
// 设备与 devserver 共用;零第三方依赖(仅 :core:model + coroutines);KMP 门保持敞开。
plugins {
    id("allbus.kotlin.jvm")
    `java-test-fixtures`
}

dependencies {
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.core)
    testImplementation(project(":fixtures"))
}
