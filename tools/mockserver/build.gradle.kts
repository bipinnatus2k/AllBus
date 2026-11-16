// mock 测试服务器:Ktor 2.3.13(CIO),serve :fixtures 数据集 + 故障注入(docs/transit-api-v1.md §3)
plugins {
    id("allbus.kotlin.jvm")
    alias(libs.plugins.kotlinSerialization)
    application
}

dependencies {
    implementation(project(":fixtures"))
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.slf4j.simple)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.core)
    testImplementation(libs.ktor.client.okhttp)
    // 合同测试:服务器实际输出 → ProtocolCodec → 领域模型
    testImplementation(project(":core:backend"))
}

application {
    mainClass.set("io.allbus.tools.mockserver.MainKt")
}
