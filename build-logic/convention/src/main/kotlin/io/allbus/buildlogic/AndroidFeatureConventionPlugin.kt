package io.allbus.buildlogic

import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.DependencyHandlerScope
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType

/**
 * feature 模块约定:库模块 + Compose + 序列化 + 统一的跨模块依赖。
 */
internal class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("allbus.android.library")
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        pluginManager.apply("org.jetbrains.kotlin.plugin.serialization")

        extensions.configure<LibraryExtension>("android") {
            buildFeatures {
                compose = true
            }
        }

        val catalog = extensions.getByType(VersionCatalogsExtension::class.java).named("libs")
        DependencyHandlerScope.of(dependencies).apply {
            add("api", project(":core:model"))
            add("implementation", project(":core:data"))
            add("implementation", project(":core:designsystem"))

            addPlatform("implementation", "koin-bom", catalog)
            addDep("implementation", "koin-android", catalog)
            addDep("implementation", "koin-androidx-compose", catalog)

            addPlatform("implementation", "compose-bom", catalog)
            addDep("implementation", "material3", catalog)
            addDep("implementation", "material-icons-core", catalog)
            addDep("implementation", "ui", catalog)
            addDep("implementation", "ui-tooling-preview", catalog)
            addDep("debugImplementation", "ui-tooling", catalog)

            addDep("implementation", "androidx-navigation-compose", catalog)
            addDep("implementation", "androidx-lifecycle-viewmodel-compose", catalog)
            addDep("implementation", "androidx-lifecycle-runtime-compose", catalog)

            // Compose UI 测试(androidTest,他机执行;JVM 免设备截图底座见 allbus.screenshots)
            addPlatform("androidTestImplementation", "compose-bom", catalog)
            addDep("androidTestImplementation", "ui-test-junit4", catalog)
            addDep("debugImplementation", "ui-test-manifest", catalog)
        }
        Unit
    }
}
