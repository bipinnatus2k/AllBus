package io.allbus.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.DependencyHandlerScope
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType

/**
 * 截图测试约定(allbus.screenshots):一次接入三套互补的截图回归工具,依赖/开关/任务全部配好,
 * 模块按需选其一写测试,无需再动构建脚本。使用前提:android library 且已启用 Compose
 * (buildFeatures.compose = true + kotlin.plugin.compose),否则 screenshotTest 源集无法编译。
 *
 * - Paparazzi(app.cash.paparazzi):JVM layoutlib 渲染,任务 record/verifyPaparazzi{Variant};
 * - Roborazzi(io.github.takahirom.roborazzi):JVM Robolectric RNG 渲染,任务 record/verify/compareRoborazzi{Variant};
 * - Compose Preview Screenshot Testing(com.android.compose.screenshot):host-side 渲染 screenshotTest
 *   源集中的 @PreviewTest @Preview,任务 update/validate{Variant}ScreenshotTest。
 *
 * Robolectric 由本插件注入 test 范围供 Roborazzi 截图渲染——本机无模拟器,金标准必须 JVM 可跑;
 * 功能型测试同样允许引入 Robolectric(按模块自行 testImplementation),唯一边界是不涉及模拟器。
 * 用法见 docs/screenshot-testing.md。
 *
 * 集中处理的两处上游 workaround:
 * - Paparazzi 在 Gradle 9 下生成 HTML 测试报告崩溃(cashapp/paparazzi#2111),
 *   按官方方案禁用 Test 任务 HTML 报告(本模块单元测试只剩 XML 报告);
 * - screenshotTest 源集需要项目级 gradle.properties 的 android.experimental.enableScreenshotTest=true
 *   (已全局开启)加上本插件写入 experimentalProperties 的模块级开关。
 */
internal class ScreenshotTestingConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("app.cash.paparazzi")
        pluginManager.apply("io.github.takahirom.roborazzi")
        pluginManager.apply("com.android.compose.screenshot")

        pluginManager.withPlugin("com.android.library") {
            extensions.configure<LibraryExtension>("android") {
                experimentalProperties["android.experimental.enableScreenshotTest"] = true
                // Robolectric 截图渲染需要合并后的资源与清单(含 ui-test-manifest 声明的测试 Activity)
                testOptions.unitTests.isIncludeAndroidResources = true
            }
        }
        // application 模块(:app)同样可写 screenshotTest 源集与 JVM 截图测试
        pluginManager.withPlugin("com.android.application") {
            extensions.configure<ApplicationExtension>("android") {
                experimentalProperties["android.experimental.enableScreenshotTest"] = true
                testOptions.unitTests.isIncludeAndroidResources = true
            }
        }

        val catalog = libs
        DependencyHandlerScope.of(dependencies).apply {
            // Roborazzi 三件套 + ComposeTestRule(JVM 下运行 createComposeRule 需要 ui-test-junit4/manifest)
            addPlatform("testImplementation", "compose-bom", catalog)
            addDep("testImplementation", "ui-test-junit4", catalog)
            addDep("testImplementation", "ui-test-manifest", catalog)
            addDep("testImplementation", "roborazzi-core", catalog)
            addDep("testImplementation", "roborazzi-compose", catalog)
            addDep("testImplementation", "robolectric", catalog)
            // Preview 截图测试:校验 API + preview 渲染器
            addDep("screenshotTestImplementation", "screenshot-validation-api", catalog)
            addDep("screenshotTestImplementation", "ui-tooling", catalog)
            addDep("screenshotTestImplementation", "ui-tooling-preview", catalog)
        }

        // Paparazzi 官方 Gradle 9 workaround(cashapp/paparazzi#2111):禁用单元测试 HTML 报告
        tasks.withType<Test>().configureEach {
            reports.html.required.set(false)
        }
        Unit
    }
}
