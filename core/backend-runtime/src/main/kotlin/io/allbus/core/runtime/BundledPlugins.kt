package io.allbus.core.runtime

/** 默认激活:离线演示插件(reference 需 mockserver/LAN)。两组合根共用同一回退。 */
const val DEFAULT_BACKEND_ID = "io.allbus.demo"

/**
 * 内置插件清单的**唯一一份**(此前 AppModule 与 WidgetGraph 各写一份且已漂移)。
 * 资产目录名(SyncPluginAssetsTask 拷入 assets/plugins/<assetRef>/)→ manifest id
 * (启停键以 manifest id 为准)。
 *
 * 新增一个内置插件:在 plugins/ 建包 + settings.gradle.kts include + 本清单加一行。
 * 本机可选插件(如 chelaile,目录不入库)也在此登记;资产缺失时装载以 peek 失败跳过,
 * 不影响构建与运行。
 */

val BUNDLED_PLUGINS: List<BundledPlugin> = listOf(
    BundledPlugin("demo", "io.allbus.demo"),
    BundledPlugin("reference", "io.allbus.reference"),
    // 真实 GTFS/GTFS-RT 示例(docs/gtfs-native.md §5):纯声明式,激活后由宿主原生下载/解析
    BundledPlugin("gtfs-elk", "io.allbus.gtfs.elk"),
    // 车来了(chelaile)全国公交实时:本地真机测试用(目录不入库,见 .git/info/exclude)
    BundledPlugin("chelaile", "io.allbus.chelaile"),
)
