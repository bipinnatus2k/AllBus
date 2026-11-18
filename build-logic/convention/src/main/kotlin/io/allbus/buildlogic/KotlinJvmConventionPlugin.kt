package io.allbus.buildlogic

import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.DependencyHandlerScope
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

/**
 * 纯 Kotlin JVM 模块约定(:core:model / :core:backend / :fixtures / :tools:mockserver 等)。
 */
internal class KotlinJvmConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        pluginManager.apply("java-library")
        pluginManager.apply("allbus.quality")

        extensions.configure<JavaPluginExtension>("java") {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }

        // Kotlin JVM target 钉扎:不显式钉扎时 Kotlin 取守护进程 JDK 默认值,与 javac 的 17 不一致会编译失败
        tasks.withType<KotlinJvmCompile>().configureEach {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }

        val catalog = extensions.getByType(VersionCatalogsExtension::class.java).named("libs")
        DependencyHandlerScope.of(dependencies).apply {
            addDep("testImplementation", "junit", catalog)
            addDep("testImplementation", "kotlinx-coroutines-test", catalog)
            addDep("testImplementation", "turbine", catalog)
        }
        Unit
    }
}
