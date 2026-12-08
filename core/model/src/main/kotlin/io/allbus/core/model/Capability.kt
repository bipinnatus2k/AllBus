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

    /** 到站增强:预测置信区间、真实车辆身份/车牌、无障碍车辆、拥挤度百分比、多车厢、站台变更。 */
    ARRIVAL_DETAILS("arrival_details"),

    /** 公告可按线路/站点/方向/行程/机构限定范围(informed_entity),并携带原因/影响/富内容。 */
    NOTICE_SCOPES("notice_scopes"),

    /** 线路/方向级票价摘要(Fares v1/v2 的产品、金额、支付方式、换乘优惠)。 */
    FARE_INFO("fare_info"),

    /** 起终点票价试算(Fares v2 规则引擎);与 [FARE_INFO] 独立,后端可只提供摘要。 */
    FARE_QUOTE("fare_quote"),

    /** 站点层级:车站/站台/出入口/通用节点、parent_station、platform_code、路径与楼层。 */
    STATION_DETAIL("station_detail"),

    /** 频率制班次:headway 展开、首末班与发车间隔。 */
    FREQUENCY_INFO("frequency_info"),

    /** 实时改道/甩站/替换站点(TripModifications 与 StopTimeProperties)。 */
    TRIP_MODIFICATIONS("trip_modifications"),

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
