package io.allbus.buildlogic

import dev.detekt.gradle.extensions.DetektExtension
import dev.detekt.gradle.extensions.FailOnSeverity
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.assign
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType
import org.jlleitschuh.gradle.ktlint.KtlintExtension

/**
 * 静态分析约定:Detekt(含 Compose 专用规则集)+ ktlint。
 *
 * 所有模块共用根目录的 config/detekt/detekt.yml 与 .editorconfig,模块自身零配置;
 * Compose 规则集注入所有模块(共享规则文件的 Compose 段需要规则集存在才能通过配置校验),
 * 非 Compose 模块没有 @Composable 声明,规则自然空转。
 */
internal class QualityConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("dev.detekt")
        pluginManager.apply("org.jlleitschuh.gradle.ktlint")

        extensions.configure<DetektExtension> {
            toolVersion = libs.findVersion("detekt").orElseThrow().requiredVersion
            // 以 detekt 官方默认规则集为基线,仅覆盖项目需要的项(buildUponDefaultConfig)
            buildUponDefaultConfig = true
            allRules = false
            parallel = true
            // 根目录唯一事实来源,避免各模块规则漂移
            config.from(rootProject.layout.projectDirectory.file("config/detekt/detekt.yml"))
            basePath.set(rootProject.layout.projectDirectory)
            failOnSeverity = FailOnSeverity.Error
        }

        // Compose 规则集(io.nlopez.compose.rules)注入所有模块:
        // 共享的 detekt.yml 含 Compose 规则段,若只在 Compose 模块加载会导致其余模块配置校验失败;
        // 非 Compose 模块不会有 @Composable 声明,规则自然空转。
        dependencies.add("detektPlugins", libs.dep("detekt-rules-compose"))

        extensions.configure<KtlintExtension> {
            version.set(libs.findVersion("ktlint").orElseThrow().requiredVersion)
            outputToConsole.set(true)
            ignoreFailures.set(false)
            filter {
                exclude("**/build/**")
                exclude("**/generated/**")
            }
        }

        // 保持 detekt 的 Android variant 任务与 ktlint 一致:只检查源码,不扫描生成目录
        tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
            exclude("**/build/**")
            exclude("**/generated/**")
            // 上游内联的 FloatingTabBar(Compose BOM 兼容性原因)保持上游实现,不做静态分析改写
            exclude("**/floatingtabbar/**")
        }
    }
}