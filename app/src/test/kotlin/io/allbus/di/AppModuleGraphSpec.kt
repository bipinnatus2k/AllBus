package io.allbus.di

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.allbus.core.backend.PluginEngine
import io.allbus.core.data.LocationProvider
import io.allbus.core.data.TransitClient
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.plugin.PluginContentReader
import io.allbus.core.plugin.QuickJsEngine
import io.allbus.core.runtime.BackendRuntime
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * DI 图回归:接口绑定必须按接口类型注册。
 * 曾经的 bug:`single { QuickJsEngine(...) }` 只注册了实现类型,
 * `PluginLoader` 依赖 `PluginEngine` 时解析失败,直到打开搜索屏才在运行时崩溃。
 *
 * 覆盖 Android 专属绑定为 JVM 替身后,解析 [BackendRuntime] 会真的跑一遍
 * 后端运行时装配(此前 pluginProvider 的 47 行装载逻辑没有任何测试执行它)。
 */
class AppModuleGraphSpec {

    @Test
    fun `plugin engine is resolvable by its interface type`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val tmp = File.createTempFile("allbus-graph", ".preferences_pb").let { it.parentFile }
        try {
            val koin = koinApplication {
                modules(
                    appModule,
                    // JVM 替身:文件型 DataStore、恒空定位、内存 reader(避免依赖 Android Context)
                    module {
                        single {
                            SettingsStore(
                                PreferenceDataStoreFactory.create(
                                    scope = scope,
                                    produceFile = { File(tmp, "graph-spec.preferences_pb") },
                                ),
                            )
                        }
                        single<LocationProvider> { FakeLocation }
                        single<PluginContentReader> { PluginContentReader { _, _ -> "" } }
                    },
                )
            }.koin
            assertTrue(koin.get<PluginEngine>() is QuickJsEngine)
            // 解析即验证装配(后端运行时是 TransitClient 的唯一装配点);解析失败会抛异常
            koin.get<BackendRuntime>()
            koin.get<TransitClient>()
            koin.get<io.allbus.core.alerting.AlertNavigation>()
        } finally {
            scope.cancel()
        }
    }
}

/** 恒空定位:JVM 图测试不触 LocationManager。 */
private object FakeLocation : LocationProvider {
    override suspend fun lastKnownLocation(): io.allbus.core.model.GeoPoint? = null
}
