import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    alias(libs.plugins.kotlinSerialization)
    id("allbus.android.library")
    alias(libs.plugins.kotlinCompose)
    id("allbus.screenshots")
}

android {
    namespace = "io.allbus.widget"
    buildFeatures {
        compose = true
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.core.ktx)
    implementation(project(":core:data"))
    implementation(project(":core:backend-runtime"))
    implementation(project(":core:alerting"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(project(":core:plugin-engine"))
    implementation(libs.androidx.work.runtime.ktx)
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.serialization.json)

    // 使用 Compose 编写小部件(Glance)
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance)
    implementation(libs.ui.tooling.preview)
    debugImplementation(libs.ui.tooling)
}
