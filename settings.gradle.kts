pluginManagement {
    // build-logic:约定插件 include build(allbus.android.library / allbus.android.feature / allbus.kotlin.jvm)
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
// 组件库改用本地 mochi-compose 的 dev-custom 分支（Navigation 3 + 新 API），
// 不再走 Maven Central 的上游 io.github.feice11:mochi-*。
includeBuild("../mochi-compose") {
    dependencySubstitution {
        substitute(module("io.github.feice11:mochi-compose")).using(project(":mochi-compose"))
        substitute(module("io.github.feice11:mochi-icons")).using(project(":mochi-icons"))
    }
}
rootProject.name = "AllBusAndroid"

// ── 组合根与小组件 ──
include(":app")
include(":widget")

// ── core 分层(见 docs/architecture.md §2) ──
include(":core:model")
include(":core:backend")
include(":core:gtfs")
include(":core:plugin-engine")
include(":core:data")
include(":core:alerting")
include(":core:backend-runtime")
include(":core:database")
include(":core:datastore")
include(":core:designsystem")
include(":core:testing")
include(":core:database-testing")
include(":core:component")

// ── 数据与工具 ──
include(":fixtures")
include(":tools:mockserver")

// ── 后端插件(JS 资源 + 直测;安装进 assets 在 P5 由 :app 拷贝) ──
include(":plugins:reference")
include(":plugins:demo")
// GTFS 原生协议族示例:纯声明式 plugin.json,无 JS(docs/gtfs-native.md §5)
include(":plugins:gtfs-elk")
// 车来了(chelaile)全国公交实时:本地真机测试用 JS 插件(不入库,见 .git/info/exclude)
include(":plugins:chelaile")

// ── feature ──
include(":feature:search")
include(":feature:routedetail")
include(":feature:stationdetail")
include(":feature:notices")
include(":feature:home")
include(":feature:settings")
include(":feature:about")
include(":feature:alert")
include(":feature:map")
