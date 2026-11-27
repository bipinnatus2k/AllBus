package io.allbus.core.model

/**
 * 后端能力封闭集。协商 = manifest.capabilities ∩ 宿主支持集(docs/architecture.md §4)。
 * wire 名与插件协议 op 名一一对应(plugin-authoring.md §4)。
 */
enum class Capability(val wireName: String) {
    ROUTE_CATALOG("route_catalog"),
    ROUTE_DETAIL("route_detail"),
    ROUTE_REALTIME("route_realtime"),
    STOP_ARRIVALS("stop_arrivals"),
    STOP_SEARCH("stop_search"),
    STOP_NEARBY("stop_nearby"),
    NOTICES("notices"),

    /**
     * 城市目录(docs/multi-backend.md §6.1):聚合型后端列出其服务的全部城市。
     * op 请求**不带 cityId**(用户正因为不知道它才需要目录)。仅 QUICKJS 族可用;
     * GTFS 一个 feed 即一个城市,不派生此项。
     */
    CITY_DIRECTORY("city_directory"),
    ;

    companion object {
        fun fromWire(name: String): Capability? = entries.firstOrNull { it.wireName == name }
    }
}
