// Room 持久化:搜索历史/收藏/小组件钉选/提醒规则/到站缓存
plugins {
    id("allbus.android.library")
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "io.allbus.core.database"

    // 迁移测试在本机 JVM 下用 Robolectric 跑(RuntimeEnvironment 提供 Context 与真实 SQLite);
    // 需要合并后的资源/清单,与截图测试模块同一开关。
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    sourceSets {
        // 导出的 schema JSON 作为测试资源:迁移测试按版本号读取建表语句,
        // 不依赖设备上的 androidTest assets。
        getByName("test").resources.srcDir("$projectDir/schemas")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    api(project(":core:model"))
    api(libs.androidx.room.runtime)
    api(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.kotlinx.coroutines.test)
    // 迁移测试:Robolectric 提供本机 Context/SQLite,无需模拟器
    testImplementation(libs.robolectric)
}
