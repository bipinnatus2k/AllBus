package io.allbus.di

import io.allbus.core.backend.PluginEngine
import io.allbus.core.plugin.PluginContentReader
import io.allbus.core.plugin.QuickJsEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * DI 图回归:接口绑定必须按接口类型注册。
 * 曾经的 bug:`single { QuickJsEngine(...) }` 只注册了实现类型,
 * `PluginLoader` 依赖 `PluginEngine` 时解析失败,直到打开搜索屏才在运行时崩溃。
 */
class AppModuleGraphSpec {

    @Test
    fun `plugin engine is resolvable by its interface type`() {
        val koin = koinApplication {
            modules(
                appModule,
                // 用内存 reader 覆盖 AndroidAssetReader,避免 JVM 单测依赖 Android Context
                module { single<PluginContentReader> { PluginContentReader { _, _ -> "" } } },
            )
        }.koin
        try {
            assertTrue(koin.get<PluginEngine>() is QuickJsEngine)
            // GTFS 原生族:具体类型(provider 校验)+ 接口类型(PluginLoader)都必须可解析
            koin.get<io.allbus.core.plugin.gtfs.GtfsBackendFactory>()
            koin.get<io.allbus.core.backend.NativeBackendFactory>()
            // 解析即验证装配;解析失败会抛异常
            koin.get<io.allbus.core.plugin.PluginLoader>()
            koin.get<io.allbus.core.alerting.AlertNavigation>()
        } finally {
            koin.close()
        }
    }
}
