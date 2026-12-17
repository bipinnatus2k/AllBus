plugins {
    id("allbus.android.feature")
    id("allbus.screenshots")
}

android {
    namespace = "io.allbus.feature.notices"
}

dependencies {
    implementation(project(":core:component"))
    implementation(project(":core:datastore"))
    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)
    implementation(libs.coil.compose)
    // Coil 2.7.0 传递 okio 3.9.0 不在离线缓存；本机已缓存并由现有 okhttp 链使用 3.15.0，
    // 仅在本模块约束到该版本（不改全局版本目录的既有依赖）。
    implementation("com.squareup.okio:okio:3.15.0")
    testImplementation(project(":core:testing"))
    testImplementation(libs.androidx.datastore.preferences)
}
