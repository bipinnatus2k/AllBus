package io.allbus.core.model

import java.time.Instant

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

enum class FareMediaType {
    NONE,
    PAPER_TICKET,
    CARD,
    CONTACTLESS,
    MOBILE,
    OTHER,
}

data class FareMedia(
    val id: String,
    val name: String? = null,
    val type: FareMediaType = FareMediaType.OTHER,
)

data class FareProduct(
    val id: String,
    val name: String? = null,
    val amount: Double? = null,
    val amountText: String? = null,
    val currency: String? = null,
    val mediaId: String? = null,
    val riderCategoryId: String? = null,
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
    val description: String? = null,
)
