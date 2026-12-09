package io.allbus.core.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import kotlin.math.abs

/**
 * 票价领域模型(GTFS Fares v1/v2 的公共投影)。
 *
 * [RouteDirection.fareInfo] 是线路级摘要；[FareQuote] 是起终点试算结果。
 * 金额用 [Double] 会引入二进制小数误差，但 GTFS 的 amount 是十进制字符串；
 * 领域层保留原始字符串 [FareInfo.amountText]，同时给展示用 [amount]。
 */
data class FareInfo(
    val productName: String? = null,
    val amount: Double? = null,
    val amountText: String? = null,
    val currency: String? = null,
    val description: String? = null,
    val paymentMethod: FarePaymentMethod? = null,
    /** 可免费/优惠换乘次数；null = 未声明。 */
    val transfers: Int? = null,
    /** 换乘有效时长(分钟)；null = 未声明。 */
    val transferDurationMinutes: Int? = null,
    val riderCategory: String? = null,
    val media: String? = null,
)

enum class FarePaymentMethod {
    ON_BOARD,
    BEFORE_BOARDING,
    UNKNOWN,
}

/** 金额展示:两位小数(ISO 4217 常见精度);-0.00 归一为 0.00。UI 层与引擎共用,不落币种。 */
fun formatFareAmount(value: Double): String =
    if (abs(value) < 0.000_001) {
        "0.00"
    } else {
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()
    }

data class FareProduct(
    val id: String,
    val name: String? = null,
    val amount: Double? = null,
    val amountText: String? = null,
    val currency: String? = null,
    val mediaId: String? = null,
    val riderCategoryId: String? = null,
)

/**
 * 换乘优惠的结构化投影(引擎计算;文案由 UI 按资源拼接,核心层不产用户可见文字)。
 * [applied] = 本次试算是否实际经过换乘;false = 只声明了可用的换乘规则。
 */
data class FareTransferInfo(
    val count: Int,
    /** null = 未声明是否加收;true = 免费;false = 加收换乘产品。 */
    val free: Boolean? = null,
    /** 换乘产品覆盖全程(fare_transfer_type=2);null = 未声明/不适用。 */
    val coversWholeJourney: Boolean? = null,
    /** 换乘有效时长(向上取整到分钟);null = 未声明。 */
    val windowMinutes: Int? = null,
    val applied: Boolean = false,
)

data class FareQuery(
    val fromStopId: StopId,
    val toStopId: StopId,
    val routeId: RouteId? = null,
    val directionId: DirectionId? = null,
    val riderCategoryId: String? = null,
    val mediaId: String? = null,
    val at: Instant? = null,
)

data class FareQuote(
    val amount: Double? = null,
    val amountText: String? = null,
    val currency: String? = null,
    val products: List<FareProduct> = emptyList(),
    val transferCount: Int? = null,
    /** 结构化换乘信息;null = 无换乘或未声明。 */
    val transferInfo: FareTransferInfo? = null,
    /** 后端自带的补充文案(自定义后端);GTFS 引擎不生成用户可见文字。 */
    val description: String? = null,
)
