package io.allbus.feature.settings

import android.net.Uri
import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.data.CityDirectory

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

    /**
     * 聚合型后端的城市目录(docs/multi-backend.md §6.1)。未声明能力的后端返回
     * [CityDirectory.NotApplicable] —— 设置页据此把该配置键渲染成普通文本框。
     */
    suspend fun cityDirectory(backendId: String): CityDirectory

    /**
     * 该后端「自动」当前会选哪座城(docs/multi-backend.md §7.2);null = 无法自动确定
     * (无定位/目录不可用/无城市在阈值内)。仅用于在设置页把「自动」显示成具体城市。
     */
    suspend fun autoCity(backendId: String): String?

    /** 配置/启停变化后释放旧插件实例,下次访问重新加载。 */
    suspend fun reloadBackends()

    /** 内置插件 id 列表(即使被禁用也需要显示开关以便重新启用);含目录扫描,调用方勿在 Main 直接读。 */
    suspend fun bundledPluginIds(): List<String>

    /** SAF 安装 zip 插件包;成功后调用方应刷新。 */
    suspend fun installPlugin(uri: Uri): Result<String>
}
