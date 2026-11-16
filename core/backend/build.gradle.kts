// 后端接缝:SPI + 协商 + ProtocolCodec + CapabilityResolver + TokenSession + DirectionAssembler
plugins {
    id("allbus.kotlin.jvm")
    alias(libs.plugins.kotlinSerialization)
}

dependencies {
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":fixtures"))
}
