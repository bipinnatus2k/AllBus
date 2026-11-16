// build-logic:约定插件构建(独立 include build)。
// 通过 pluginManagement includeBuild 供主构建按 id 解析 allbus.* 约定插件。
dependencyResolutionManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}
rootProject.name = "build-logic"
include(":convention")
