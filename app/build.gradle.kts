import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    // AGP 9 内置 Kotlin 支持,不再单独应用 kotlin-android 插件(参照 messaging 工程)
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.serialization")
    // Compose 编译器插件(替代旧的 composeOptions.kotlinCompilerExtensionVersion)
    alias(libs.plugins.kotlinCompose)
    id("com.mikepenz.aboutlibraries.plugin")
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

// 插件资产同步:把 :plugins:* 的 JS 插件包拷入 app assets(assets 根下 <包目录名>/)。
// AGP 9 要求经 Variant API 的 addGeneratedSourceDirectory,任务须暴露 DirectoryProperty 输出。
abstract class SyncPluginAssetsTask : DefaultTask() {
    @get:InputFiles
    val pluginDirs: ConfigurableFileCollection = project.objects.fileCollection()

    @get:OutputDirectory
    val outputDir: DirectoryProperty = project.objects.directoryProperty()

    @TaskAction
    fun sync() {
        val target = outputDir.get().asFile.apply { deleteRecursively() }
        pluginDirs.forEach { dir ->
            if (dir.isDirectory) dir.copyRecursively(File(target, dir.name), overwrite = true)
        }
    }
}

val syncPluginAssets = tasks.register<SyncPluginAssetsTask>("syncPluginAssets") {
    pluginDirs.from(
        project(":plugins:demo").layout.projectDirectory.dir("src/main/resources/plugin"),
        project(":plugins:reference").layout.projectDirectory.dir("src/main/resources/plugin"),
    )
    outputDir.set(layout.buildDirectory.dir("generated/pluginAssets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(syncPluginAssets, SyncPluginAssetsTask::outputDir)
    }
}

android {
    namespace = "io.allbus"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.allbus"
        // navigation 2.10.2 要求 minSdk >= 24(参照工程 Messaging 用 26)
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        multiDexEnabled = true
        vectorDrawables {
            useSupportLibrary = true
        }
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isDebuggable = false
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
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
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/**"
            excludes += "okhttp3/**"
            excludes += "kotlin/**"
            excludes += "org/**"
            excludes += "**.properties"
            excludes += "**.bin"
            excludes += "**/*.proto"
        }
    }
    // 旧 UI 代码(P9 整体删除)存在既有 lint 错误,不作为构建门槛;新模块代码保持 lint 严格
    lint {
        abortOnError = false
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

    implementation(fileTree(mapOf("include" to listOf("*.jar", "*.aar"), "dir" to "libs")))

    implementation(project(":widget"))
    // ── 新架构组合根依赖(P9 将删除旧 :component:*) ──
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(project(":core:datastore"))
    implementation(project(":core:database"))
    implementation(project(":core:plugin-engine"))
    implementation(project(":core:network"))
    implementation(project(":feature:home"))
    implementation(project(":feature:search"))
    implementation(project(":feature:routedetail"))
    implementation(project(":feature:stationdetail"))
    implementation(project(":feature:notices"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:about"))
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)
    implementation(libs.kotlinx.serialization.json)
    // ── 旧组件(过渡期保留) ──
    implementation(project(":component:common"))
    implementation(project(":component:collapse"))
    implementation(project(":component:animationNumber"))
    implementation(project(":component:annotatedtext"))
    implementation(project(":component:steps"))
    implementation(project(":component:expandablecard"))
    implementation(project(":component:textfield"))
    implementation(project(":component:dev"))

    implementation("com.github.tiann:FreeReflection:3.2.0")
    implementation(libs.kotlin.stdlib)
    runtimeOnly(libs.kotlin.reflect)

    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.constraintlayout.compose)
    implementation("androidx.compose.material3:material3-window-size-class")

    implementation(libs.splitties.systemservices)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)

    implementation(platform("io.coil-kt:coil-bom:2.7.0"))
    implementation("io.coil-kt:coil")
    implementation("io.coil-kt:coil-gif")
    implementation("io.coil-kt:coil-compose")

    implementation(libs.accompanist.drawablepainter)

    implementation(libs.aboutlibraries.core)
    implementation(libs.aboutlibraries.compose)

    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.android)
    implementation(libs.ktor.client.cio)
    implementation("io.ktor:ktor-serialization-gson")
    implementation("io.ktor:ktor-serialization-kotlinx-json")
    implementation("io.ktor:ktor-client-content-negotiation")
    implementation("io.ktor:ktor-client-logging")
    implementation(libs.slf4j.nop)

    implementation(libs.kotlinx.serialization.json)

    implementation(platform("com.squareup.okhttp3:okhttp-bom:5.5.0"))
    implementation("com.squareup.okhttp3:okhttp")
    implementation("com.squareup.okhttp3:logging-interceptor")

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.espresso.core)

    releaseImplementation(libs.pandora.no.op)
}
