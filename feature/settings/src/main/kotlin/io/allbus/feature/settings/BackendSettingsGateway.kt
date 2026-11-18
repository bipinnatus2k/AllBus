package io.allbus.feature.settings

import android.net.Uri
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.ProviderConfig

/**
 * 设置页需要的后端/插件配置操作。由 :app 组合根用 SettingsStore + BackendRegistry 实现,
 * 避免 feature 模块直接依赖 :core:datastore。
 */
interface BackendSettingsGateway {

    suspend fun activeBackendId(): String?

    suspend fun setActiveBackendId(id: String)

    suspend fun isPluginEnabled(pluginId: String): Boolean

    suspend fun setPluginEnabled(pluginId: String, enabled: Boolean)

    suspend fun backendConfig(manifest: BackendManifest): ProviderConfig

    suspend fun setBackendValue(backendId: String, key: String, value: String, secret: Boolean)

    /** 配置/启停变化后释放旧插件实例,下次访问重新加载。 */
    suspend fun reloadBackends()

    /** 内置插件 id 列表(即使被禁用也需要显示开关以便重新启用)。 */
    fun bundledPluginIds(): List<String>

    /** SAF 安装 zip 插件包;成功后调用方应刷新。 */
    suspend fun installPlugin(uri: Uri): Result<String>
}
