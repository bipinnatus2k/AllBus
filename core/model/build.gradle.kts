// 纯 Kotlin 领域模型(docs/architecture.md §3);仅为导航路由强类型 id 引入序列化注解
plugins {
    id("allbus.kotlin.jvm")
    alias(libs.plugins.kotlinSerialization)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
}
