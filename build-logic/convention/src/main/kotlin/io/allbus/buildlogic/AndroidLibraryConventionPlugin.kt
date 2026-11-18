package io.allbus.buildlogic

import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.DependencyHandlerScope
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

/**
 * Android 库模块约定。AGP 9 内置 Kotlin 支持,不再单独应用 kotlin-android 插件(参照 messaging 工程)。
 */
internal class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        pluginManager.apply("allbus.quality")

        extensions.configure<LibraryExtension>("android") {
            compileSdk = 37
            defaultConfig {
                minSdk = 24
                // instrumented 测试统一用 AndroidJUnit4(本机无模拟器,他机执行)
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
                isCoreLibraryDesugaringEnabled = true
            }
        }

        // Kotlin JVM target 钉扎,镜像 messaging.android.library 约定(Java 17 一致性)
        tasks.withType<KotlinJvmCompile>().configureEach {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }

        val catalog = extensions.getByType(VersionCatalogsExtension::class.java).named("libs")
        DependencyHandlerScope.of(dependencies).apply {
            addDep("coreLibraryDesugaring", "core-jdk-desugaring", catalog)
            addDep("testImplementation", "junit", catalog)
            addDep("testImplementation", "kotlinx-coroutines-test", catalog)
            addDep("testImplementation", "turbine", catalog)
            addDep("androidTestImplementation", "androidx-test-ext-junit", catalog)
            addDep("androidTestImplementation", "espresso-core", catalog)
            addDep("androidTestImplementation", "kotlinx-coroutines-test", catalog)
        }
        Unit
    }
}
