import java.io.File
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    // AGP 9 内置 Kotlin 支持,不再单独应用 kotlin-android 插件(参照 messaging 工程)
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.serialization")
    // Compose 编译器插件(替代旧的 composeOptions.kotlinCompilerExtensionVersion)
    alias(libs.plugins.kotlinCompose)
    id("com.mikepenz.aboutlibraries.plugin")
    // 静态分析:Detekt(含 Compose 规则集)+ ktlint
    id("allbus.quality")
    // 截图测试三件套(application 模块同样支持 screenshotTest 源集与 JVM 截图)
    id("allbus.screenshots")
}

// :core:plugin-engine 是 JVM 模块,其 quickjs-kt GMM 依赖在 JVM 解析为 desktop 变体;
// Android 运行时经 replacement 切换为 android 变体(打包 arm64 .so),避免桌面 dll 与设备 so 双份。
dependencies {
    modules {
        module("io.github.dokar3:quickjs-kt") {
            replacedBy("io.github.dokar3:quickjs-kt-android", "android runtime natives")
        }
    }
}

// 插件资产同步:把 :plugins:* 的 JS 插件包拷入 app assets(assets/plugins/<包名>/)。
// AGP 9 要求经 Variant API 的 addGeneratedSourceDirectory,任务须暴露 DirectoryProperty 输出。
abstract class SyncPluginAssetsTask : DefaultTask() {
    @get:InputFiles
    val pluginDirs: ConfigurableFileCollection = project.objects.fileCollection()

    @get:OutputDirectory
    val outputDir: DirectoryProperty = project.objects.directoryProperty()

    @TaskAction
    fun sync() {
        val pluginsRoot = File(outputDir.get().asFile.apply { deleteRecursively() }, "plugins")
            .apply { mkdirs() }
        pluginDirs.forEach { dir ->
            if (dir.isDirectory) dir.copyRecursively(File(pluginsRoot, dir.name), overwrite = true)
        }
    }
}

val syncPluginAssets = tasks.register<SyncPluginAssetsTask>("syncPluginAssets") {
    // 每个插件一个独立目录:assets/plugins/demo、assets/plugins/reference、assets/plugins/gtfs-elk
    pluginDirs.from(
        project(":plugins:demo").layout.projectDirectory.dir("src/main/resources/plugin/demo"),
        project(":plugins:reference").layout.projectDirectory.dir("src/main/resources/plugin/reference"),
        project(":plugins:gtfs-elk").layout.projectDirectory.dir("src/main/resources/plugin/gtfs-elk"),
        // 本地测试插件(目录不入库)
        project(":plugins:chelaile").layout.projectDirectory.dir("src/main/resources/plugin/chelaile"),
    )
    outputDir.set(layout.buildDirectory.dir("generated/pluginAssets"))
}

// aboutlibraries 10.8.3 的 Android 扩展仍走旧 AppExtension,AGP 9 下不会自动把
// aboutlibraries.json 挂进 res/raw;这里经 Variant API 显式接入生成结果。
abstract class SyncAboutLibrariesTask : DefaultTask() {
    @get:InputFile
    val sourceJson: RegularFileProperty = project.objects.fileProperty()

    @get:OutputDirectory
    val outputDir: DirectoryProperty = project.objects.directoryProperty()

    @TaskAction
    fun sync() {
        val raw = File(outputDir.get().asFile, "raw").apply { mkdirs() }
        sourceJson.get().asFile.copyTo(File(raw, "aboutlibraries.json"), overwrite = true)
    }
}

val syncAboutLibraries = tasks.register<SyncAboutLibrariesTask>("syncAboutLibrariesRes") {
    dependsOn("exportLibraryDefinitions")
    sourceJson.set(layout.buildDirectory.file("generated/aboutLibraries/aboutlibraries.json"))
    outputDir.set(layout.buildDirectory.dir("generated/aboutLibrariesRes"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(syncPluginAssets, SyncPluginAssetsTask::outputDir)
        variant.sources.res?.addGeneratedSourceDirectory(syncAboutLibraries, SyncAboutLibrariesTask::outputDir)
    }
}

// 本地签名材料不入库(.gitignore);存在时 release 用真实 keystore,否则回退 debug 签名。
val localKeystore = File(rootProject.projectDir, "keystore.properties")
    .takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use { load(it) } } }

android {
    namespace = "io.allbus"
    compileSdk = 37
    signingConfigs {
        if (localKeystore != null) {
            create("release") {
                storeFile = rootProject.file(localKeystore.getProperty("storeFile"))
                storePassword = localKeystore.getProperty("storePassword")
                keyAlias = localKeystore.getProperty("keyAlias")
                keyPassword = localKeystore.getProperty("keyPassword")
            }
        }
    }
    defaultConfig {
        applicationId = "io.allbus"
        minSdk = 24
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        multiDexEnabled = true
        vectorDrawables {
            useSupportLibrary = true
        }
        // 不限制 ABI:quickjs-kt-android 与 datastore 均提供 arm64/armeabi-v7a/x86/x86_64,
        // 以便他机模拟器(x86_64)与真机都能加载 native 库
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isDebuggable = false
            isJniDebuggable = false
            // 无 keystore.properties 时保持未签名 release,绝不回退 debug 签名
            if (localKeystore != null) signingConfig = signingConfigs.getByName("release")
            multiDexEnabled = true
        }
        debug {
            isDebuggable = true
            isJniDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            multiDexEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "META-INF/AL2.0"
            excludes += "META-INF/LGPL2.1"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/*.SF"
            excludes += "META-INF/*.RSA"
            excludes += "META-INF/*.DSA"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/LICENSE*"
            excludes += "META-INF/NOTICE*"
            // 保留 META-INF/services(OkHttp/Ktor 的服务发现)与 Kotlin metadata
            excludes += "**/*.proto"
        }
    }
    // 旧 UI 已删除;新代码保持 lint 严格(警告不阻断,错误阻断)
    lint {
        abortOnError = true
    }
}

// Kotlin JVM target 钉扎(镜像 messaging.android.application 约定)
tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    coreLibraryDesugaring(libs.core.jdk.desugaring)
    // JVM 图测试用文件型 DataStore 顶替 Android 单例(docs 工单 08:组合根可在 JVM 验证装配)
    testImplementation(libs.androidx.datastore.preferences)

    implementation(project(":widget"))
    // ── 组合根:装配 core + feature(UI 只见 model/data 的 Flow/Outcome) ──
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(project(":core:backend-runtime"))
    implementation(project(":core:alerting"))
    implementation(project(":core:datastore"))
    implementation(project(":core:database"))
    implementation(project(":core:plugin-engine"))
    implementation(project(":core:component"))
    implementation(project(":feature:home"))
    implementation(project(":feature:search"))
    implementation(project(":feature:routedetail"))
    implementation(project(":feature:stationdetail"))
    implementation(project(":feature:notices"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:alert"))
    implementation(project(":feature:about"))
    implementation(project(":feature:map"))
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    implementation(platform(libs.compose.bom))
    implementation("androidx.compose.animation:animation")
    implementation(libs.ui)
    implementation(libs.activity.compose)

    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Navigation 3:typed 路由栈与 MochiNavHost(dev-custom)的导航契约;ViewModel 域交给官方条目装饰器
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    // Core (required — provides the base API)
    implementation("com.mohamedrejeb.calf:calf-permissions-core:0.14.0")

// Add only the permissions you need:
    implementation("com.mohamedrejeb.calf:calf-permissions-camera:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-microphone:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-gallery:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-location:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-background-location:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-bluetooth:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-contacts:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-calendar:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-notifications:0.14.0")
    implementation("com.mohamedrejeb.calf:calf-permissions-wifi:0.14.0")

    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.slf4j.nop)

    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
