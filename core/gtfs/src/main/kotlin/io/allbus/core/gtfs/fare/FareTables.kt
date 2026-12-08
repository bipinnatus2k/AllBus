package io.allbus.core.gtfs.fare

/**
 * GTFS Fares v1/v2 原始行(不可变;摄入期已做空白/坏行容错)。
 *
 * 单独成包而不是塞进索引:规则匹配是纯函数(FareEngine),快照只需把行原样持久化,
 * 与 `GtfsStaticIndex` 的紧凑数组表示解耦。字段名/枚举语义以 GTFS 官方 reference 为准。
 */
data class FareAttribute(
    val fareId: String,
    val priceText: String?,
    val price: Double?,
    val currency: String?,
    /** 0 = 车上支付,1 = 上车前支付;null = 未声明/非法。 */
    val paymentMethod: Int?,
    /** 0/1/2;null = 不限次数(GTFS 空值语义)。 */
    val transfers: Int?,
    val agencyId: String?,
    val transferDurationSeconds: Int?,
)

/** fare_rules.txt:fare_id 必填,其余字段为区域/线路约束(空 = 不限)。 */
data class FareRule(
    val fareId: String,
    val routeId: String? = null,
    val originId: String? = null,
    val destinationId: String? = null,
    val containsId: String? = null,
)

data class FareMediaRow(
    val id: String,
    val name: String?,
    /** 0=None,1=纸质票,2=交通卡,3=cEMV,4=移动 App;未知保留 null。 */
    val type: Int?,
)

data class FareProductRow(
    val id: String,
    val name: String?,
    val riderCategoryId: String?,
    val mediaId: String?,
    val amountText: String?,
    val amount: Double?,
    val currency: String?,
)

data class FareLegRuleRow(
    val legGroupId: String?,
    val networkId: String?,
    val fromAreaId: String?,
    val toAreaId: String?,
    val fromTimeframeGroupId: String?,
    val toTimeframeGroupId: String?,
    val fareProductId: String,
    /** 官方语义:最高值优先;空值视为 0。 */
    val rulePriority: Int?,
)

data class FareTransferRuleRow(
    val fromLegGroupId: String?,
    val toLegGroupId: String?,
    /** -1 = 不限;1..n = 该规则最多可跨的连续换乘次数。 */
    val transferCount: Int?,
    val durationLimitSeconds: Int?,
    /** 0..3,见官方 duration_limit_type;null = 未声明/未知。 */
    val durationLimitType: Int?,
    /** 0=A+AB,1=A+AB+B,2=AB;null = 未声明/非法(按 0 处理)。 */
    val fareTransferType: Int?,
    val fareProductId: String?,
)

data class FareLegJoinRuleRow(
    val fromNetworkId: String?,
    val toNetworkId: String?,
    val fromStopId: String?,
    val toStopId: String?,
)

data class AreaRow(val id: String, val name: String?)

data class StopAreaRow(val areaId: String, val stopId: String)

data class NetworkRow(val id: String, val name: String?)

data class RouteNetworkRow(val networkId: String, val routeId: String)

data class RiderCategoryRow(
    val id: String,
    val name: String?,
    /** GTFS 必填枚举,空/非法按 false;true = 默认展示类别。 */
    val isDefault: Boolean?,
    val eligibilityUrl: String?,
)

/** timeframes.txt:service_id 决定生效日,start/end 为本地时间秒;空 start=0、空 end=24h。 */
data class TimeframeRow(
    val groupId: String,
    val startSeconds: Int?,
    val endSeconds: Int?,
    val serviceId: String?,
)

/**
 * 一个 feed 的全部票价表。全部列表按文件行序保存(匹配平局时保持确定性)。
 * [presentFiles] 记录 zip 中实际出现的票价文件名——文件存在但 0 条合法行时仍用于
 * 派生 FARE_INFO 能力(「有票价数据源」比「有可展示行」更接近事实)。
 */
data class FareTables(
    val v1Attributes: List<FareAttribute> = emptyList(),
    val v1Rules: List<FareRule> = emptyList(),
    val media: List<FareMediaRow> = emptyList(),
    val products: List<FareProductRow> = emptyList(),
    val legRules: List<FareLegRuleRow> = emptyList(),
    val transferRules: List<FareTransferRuleRow> = emptyList(),
    val legJoinRules: List<FareLegJoinRuleRow> = emptyList(),
    val areas: List<AreaRow> = emptyList(),
    val stopAreas: List<StopAreaRow> = emptyList(),
    val networks: List<NetworkRow> = emptyList(),
    val routeNetworks: List<RouteNetworkRow> = emptyList(),
    val riderCategories: List<RiderCategoryRow> = emptyList(),
    val timeframes: List<TimeframeRow> = emptyList(),
    val presentFiles: Set<String> = emptySet(),
) {
    val isEmpty: Boolean
        get() = presentFiles.isEmpty() &&
            v1Attributes.isEmpty() && v1Rules.isEmpty() &&
            media.isEmpty() && products.isEmpty() && legRules.isEmpty() &&
            transferRules.isEmpty() && legJoinRules.isEmpty() && areas.isEmpty() &&
            stopAreas.isEmpty() && networks.isEmpty() && routeNetworks.isEmpty() &&
            riderCategories.isEmpty() && timeframes.isEmpty()

    val hasAnyFareFile: Boolean get() = presentFiles.isNotEmpty()

    /** v1:有票价属性才有可展示摘要。 */
    val hasV1: Boolean get() = v1Attributes.isNotEmpty()

    /** v2:产品/leg 规则是报价的最小前提(仅 transfer/timeframe 不足以报价)。 */
    val hasV2: Boolean get() = products.isNotEmpty() || legRules.isNotEmpty()
}
