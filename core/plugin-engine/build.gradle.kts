// QuickJS 插件引擎:纯 JVM 模块(GMM 依赖在 JVM 项目解析为 desktop 变体,单元测试可本机跑;
// Android 运行时由 :app 的 GMM replacement 切换为 quickjs-kt-android 打包设备 .so)。
plugins {
    id("allbus.kotlin.jvm")
    alias(libs.plugins.kotlinSerialization)
}

dependencies {
    api(project(":core:backend"))
    api(project(":core:gtfs"))
    implementation(libs.quickjs.kt)
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.ktor.client.mock)
    testImplementation(project(":fixtures"))
    testImplementation(testFixtures(project(":core:gtfs")))
}

// 插件包拷入本模块测试资源(避免依赖跨模块 jar 资源加载)
val pluginTestResourcesDir = layout.buildDirectory.dir("generated/testPlugins")
val copyPluginTestResources = tasks.register<Copy>("copyPluginTestResources") {
    from(project(":plugins:demo").fileTree("src/main/resources/plugin"))
    from(project(":plugins:reference").fileTree("src/main/resources/plugin"))
    from(project(":plugins:gtfs-elk").fileTree("src/main/resources/plugin"))
    // 本地测试插件(不入库)
    from(project(":plugins:chelaile").fileTree("src/main/resources/plugin"))
    into(pluginTestResourcesDir)
}

sourceSets {
    test {
        resources.srcDir(copyPluginTestResources.map { it.destinationDir })
    }
}

tasks.named("processTestResources") {
    dependsOn(copyPluginTestResources)
}
