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
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
rootProject.name = "AllBusAndroid"

// ── 组合根与小组件 ──
include(":app")
include(":widget")

// ── core 分层(见 docs/architecture.md §2) ──
include(":core:model")
include(":core:backend")
include(":core:plugin-engine")
include(":core:network")
include(":core:data")
include(":core:alerting")
include(":core:database")
include(":core:datastore")
include(":core:designsystem")
include(":core:testing")

// ── 数据与工具 ──
include(":fixtures")
include(":tools:mockserver")

// ── 后端插件(JS 资源 + 直测;安装进 assets 在 P5 由 :app 拷贝) ──
include(":plugins:reference")
include(":plugins:demo")

// ── feature ──
include(":feature:search")
include(":feature:routedetail")
include(":feature:stationdetail")
include(":feature:notices")
include(":feature:home")
include(":feature:settings")
include(":feature:about")

// ── 旧组件库(重设计期间保留编译,P6 并入 :core:designsystem 后于 P9 删除) ──
include(":component:collapse")
include(":component:steps")
include(":component:common")
include(":component:animationNumber")
include(":component:annotatedtext")
include(":component:expandablecard")
include(":component:textfield")
include(":component:dev")
