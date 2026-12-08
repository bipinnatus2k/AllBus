package io.allbus.core.gtfs.fare

import io.allbus.core.gtfs.time.GtfsTime
import io.allbus.core.gtfs.time.ServiceCalendar
import io.allbus.core.model.DirectionId
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FarePaymentMethod
import io.allbus.core.model.FareProduct
import io.allbus.core.model.FareQuery
import io.allbus.core.model.FareQuote
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.ceil

/** 报价用的单腿(同一线路上的起终点);FareQuery 对应单腿,多腿仅供引擎内部/测试。 */
data class FareLeg(
    val routeId: RouteId?,
    val fromStopId: StopId,
    val toStopId: StopId,
    val directionId: DirectionId? = null,
)

/**
 * GTFS 票价规则引擎(docs/gtfs-native.md Fares v1/v2):
 *
 * - [summaryForRoute]:v1 fare_attributes × fare_rules → 线路级最便宜票价摘要;
 * - [quote]:v2 fare_leg_rules/fare_products 优先,无 v2 命中时回落 v1;
 * - 空字段一律按通配处理(network/area/timeframe);rule_priority 按官方语义**最高值优先**,
 *   空值视为 0。
 *
 * 纯函数:不碰网络/文件;时间只来自入参 [Instant](timeframes 用 feed 时区 [zone] 换算)。
 * 多腿报价 [quoteForLegs] 实现 fare_transfer_type 的 A+AB / A+AB+B / AB 语义;
 * fare_leg_join_rules 已解析但未参与 effective-fare-leg 合并(诚实记录,见实施报告)。
 */
class FareEngine(
    private val tables: FareTables,
    private val calendar: ServiceCalendar? = null,
    private val zone: ZoneId = ZoneId.of("UTC"),
) {

    /** v1 线路票价:匹配该线路(含无 route_id 的通配规则)的最便宜票价;无命中 → null。 */
    fun summaryForRoute(routeId: RouteId): FareInfo? {
        if (tables.v1Attributes.isEmpty()) return null
        val matching = v1FareIdsFor(routeId)
        if (matching.isEmpty()) return null
        val attr = tables.v1Attributes
            .asSequence()
            .filter { it.fareId in matching }
            .filter { it.price != null || !it.priceText.isNullOrBlank() }
            .minWithOrNull(compareBy({ it.price ?: Double.MAX_VALUE }, { it.fareId }))
            ?: return null
        return attr.toFareInfo()
    }

    /**
     * 单腿报价:v2 有产品/leg 规则时先试 v2,未命中回落 v1。
     * null = 无可用票价数据/规则不命中(调用方映射 Empty)。
     */
    fun quote(query: FareQuery): FareQuote? {
        if (tables.hasV2) {
            quoteForLegs(
                legs = listOf(
                    FareLeg(
                        routeId = query.routeId,
                        fromStopId = query.fromStopId,
                        toStopId = query.toStopId,
                        directionId = query.directionId,
                    ),
                ),
                at = query.at,
                riderCategoryId = query.riderCategoryId,
                mediaId = query.mediaId,
            )?.let { return it }
        }
        val info = query.routeId?.let(::summaryForRoute) ?: return null
        return FareQuote(
            amount = info.amount,
            amountText = info.amountText,
            currency = info.currency,
            transferCount = info.transfers,
            description = info.description,
        )
    }

    /**
     * 多腿报价:按 [fareTransferType] 处理换乘成本。
     *
     * 官方 A→B→C 语义:type 0 = A+AB / S+BC;type 1 = A+AB+B / S+BC+C;
     * type 2 = AB / S+BC。无法同时确定换乘时刻时(只有 [at] 为行程起点),
     * duration_limit 只做「非正数即失效」判定;正数限额视为可通过(见实施报告)。
     */
    @Suppress("CyclomaticComplexMethod") // 多腿 × 换乘类型 × 通配匹配的集中判定
    fun quoteForLegs(
        legs: List<FareLeg>,
        at: Instant?,
        riderCategoryId: String? = null,
        mediaId: String? = null,
    ): FareQuote? {
        if (legs.isEmpty()) return null
        val resolved = legs.map { leg ->
            val rule = matchLegRule(leg, at) ?: return null
            ResolvedLeg(rule, selectProduct(rule.fareProductId, riderCategoryId, mediaId))
        }
        val products = ArrayList<FareProduct>()
        var total = resolved.first().amount ?: 0.0
        var amountKnown = resolved.first().amount != null
        resolved.first().product?.let { products.add(it.toDomain()) }

        var appliedTransfers = 0
        var lastTransferType: Int? = null
        var lastTransferFree: Boolean? = null
        var lastDurationLimit: Int? = null
        for (i in 1 until resolved.size) {
            val prev = resolved[i - 1].rule
            val cur = resolved[i]
            val transfer = matchTransferRule(prev.legGroupId, cur.rule.legGroupId, i)
            if (transfer == null) {
                total += cur.amount ?: 0.0
                if (cur.amount == null) amountKnown = false
                cur.product?.let { products.add(it.toDomain()) }
                continue
            }
            val transferAmount = transfer.fareProductId
                ?.let { selectProduct(it, riderCategoryId, mediaId) }
                ?.let { p ->
                    products.add(p.toDomain())
                    p.amount
                }
                ?: 0.0
            when (transfer.fareTransferType ?: 0) {
                1 -> {
                    total += transferAmount + (cur.amount ?: 0.0)
                    if (cur.amount == null) amountKnown = false
                    cur.product?.let { products.add(it.toDomain()) }
                }
                2 -> total = if (i == 1) transferAmount else total + transferAmount
                else -> total += transferAmount
            }
            appliedTransfers++
            lastTransferType = transfer.fareTransferType ?: 0
            lastTransferFree = transfer.fareProductId == null || transferAmount == 0.0
            lastDurationLimit = transfer.durationLimitSeconds
        }

        val description = when {
            appliedTransfers > 0 -> transferDescription(appliedTransfers, lastTransferFree, lastTransferType, lastDurationLimit)
            else -> availableTransferSummary(resolved.first().rule.legGroupId)
        }
        return FareQuote(
            amount = if (amountKnown) total else null,
            amountText = if (amountKnown) formatAmount(total) else null,
            currency = products.firstNotNullOfOrNull { it.currency },
            products = products.distinctBy { listOf(it.id, it.riderCategoryId, it.mediaId) },
            transferCount = if (appliedTransfers > 0) appliedTransfers else null,
            description = description,
        )
    }

    // ── v1 ──

    private fun v1FareIdsFor(routeId: RouteId): Set<String> {
        val explicit = HashSet<String>()
        var hasRules = false
        for (rule in tables.v1Rules) {
            hasRules = true
            when {
                rule.routeId == null -> explicit.add(rule.fareId) // 无线路约束 = 通配
                rule.routeId == routeId.raw -> explicit.add(rule.fareId)
            }
        }
        // fare_rules.txt 缺失(GTFS v1 允许)→ 全部 fare_attributes 适用于所有线路
        return if (!hasRules) tables.v1Attributes.mapTo(HashSet()) { it.fareId } else explicit
    }

    private fun FareAttribute.toFareInfo(): FareInfo {
        val minutes = transferDurationSeconds?.let { ceil(it / 60.0).toInt().coerceAtLeast(1) }
        val description = buildString {
            when {
                transfers == null -> append("不限次换乘")
                transfers == 0 -> append("不可换乘")
                transfers == 1 -> append("可免费换乘 1 次")
                else -> append("可免费换乘 $transfers 次")
            }
            if (minutes != null) append(" · $minutes 分钟内有效")
        }
        return FareInfo(
            amount = price,
            amountText = priceText,
            currency = currency,
            description = description,
            paymentMethod = when (paymentMethod) {
                0 -> FarePaymentMethod.ON_BOARD
                1 -> FarePaymentMethod.BEFORE_BOARDING
                else -> null
            },
            transfers = transfers,
            transferDurationMinutes = minutes,
        )
    }

    // ── v2 匹配 ──

    private class ResolvedLeg(val rule: FareLegRuleRow, val product: FareProductRow?) {
        val amount: Double? get() = product?.amount
    }

    private fun matchLegRule(leg: FareLeg, at: Instant?): FareLegRuleRow? {
        val networks = networksForRoute(leg.routeId)
        val fromAreas = areasForStop(leg.fromStopId)
        val toAreas = areasForStop(leg.toStopId)
        val whenZoned = at?.atZone(zone)
        var best: FareLegRuleRow? = null
        var bestPriority = Int.MIN_VALUE
        for (rule in tables.legRules) {
            if (!networkMatches(rule.networkId, networks)) continue
            if (!areaMatches(rule.fromAreaId, fromAreas)) continue
            if (!areaMatches(rule.toAreaId, toAreas)) continue
            if (!timeframeMatches(rule.fromTimeframeGroupId, whenZoned)) continue
            if (!timeframeMatches(rule.toTimeframeGroupId, whenZoned)) continue
            val priority = rule.rulePriority ?: 0
            if (priority > bestPriority) {
                best = rule
                bestPriority = priority
            }
        }
        return best
    }

    /** route_networks.txt 缺失 → GTFS 语义:route_id 自身即 network_id。 */
    private fun networksForRoute(routeId: RouteId?): Set<String> {
        if (routeId == null) return emptySet()
        if (tables.routeNetworks.isEmpty()) return setOf(routeId.raw)
        return tables.routeNetworks.asSequence()
            .filter { it.routeId == routeId.raw }
            .mapTo(HashSet()) { it.networkId }
    }

    private fun areasForStop(stopId: StopId): Set<String> = tables.stopAreas.asSequence()
        .filter { it.stopId == stopId.raw }
        .mapTo(HashSet()) { it.areaId }

    private fun networkMatches(ruleNetworkId: String?, networks: Set<String>): Boolean =
        ruleNetworkId.isNullOrBlank() || ruleNetworkId in networks

    private fun areaMatches(ruleAreaId: String?, areas: Set<String>): Boolean =
        ruleAreaId.isNullOrBlank() || ruleAreaId in areas

    /** 空 start=00:00:00,空 end=24:00:00;service_id 有日历时按当日生效判定。 */
    private fun timeframeMatches(groupId: String?, at: ZonedDateTime?): Boolean {
        if (groupId.isNullOrBlank()) return true
        val rows = tables.timeframes.filter { it.groupId == groupId }
        if (rows.isEmpty()) return false
        if (at == null) return true // 无时间输入 → 无法判定,宽松通过
        val seconds = at.toLocalTime().toSecondOfDay()
        val date = at.toLocalDate()
        return rows.any { row ->
            val serviceOk = row.serviceId.isNullOrBlank() ||
                calendar == null || calendar.operates(row.serviceId, date)
            val start = row.startSeconds ?: 0
            val end = row.endSeconds ?: 86_400
            val inWindow = if (start <= end) seconds >= start && seconds < end else seconds >= start || seconds < end
            serviceOk && inWindow
        }
    }

    /**
     * 同一 fare_product_id 可有多个 (rider_category, media) 价格变体:
     * 指定类别/媒介优先精确命中,否则回退空值(适用于任意类别)/默认类别,最后取文件首行。
     */
    fun selectProduct(productId: String, riderCategoryId: String? = null, mediaId: String? = null): FareProductRow? {
        val candidates = tables.products.filter { it.id == productId }
        if (candidates.isEmpty()) return null
        val defaultCategory = tables.riderCategories.firstOrNull { it.isDefault == true }?.id
        val byCategory = when {
            !riderCategoryId.isNullOrBlank() ->
                candidates.filter { it.riderCategoryId == riderCategoryId }
                    .ifEmpty { candidates.filter { it.riderCategoryId == null } }
            defaultCategory != null ->
                candidates.filter { it.riderCategoryId == defaultCategory }
                    .ifEmpty { candidates.filter { it.riderCategoryId == null } }
            else -> candidates.filter { it.riderCategoryId == null }
        }.ifEmpty { candidates }
        if (mediaId.isNullOrBlank()) return byCategory.first()
        return byCategory.filter { it.mediaId == mediaId }
            .ifEmpty { byCategory.filter { it.mediaId == null } }
            .ifEmpty { byCategory }
            .first()
    }

    private fun matchTransferRule(
        fromGroup: String?,
        toGroup: String?,
        transferIndex: Int,
    ): FareTransferRuleRow? {
        if (transferIndex <= 0) return null
        val candidates = tables.transferRules.filter { rule ->
            (rule.fromLegGroupId.isNullOrBlank() || rule.fromLegGroupId == fromGroup) &&
                (rule.toLegGroupId.isNullOrBlank() || rule.toLegGroupId == toGroup) &&
                transferCountAllows(rule.transferCount, transferIndex) &&
                durationAllows(rule.durationLimitSeconds)
        }
        if (candidates.isEmpty()) return null
        // 官方:多条不同 transfer_count 时选「>= 当前换乘次数的最小值」;-1 = 不限。
        return candidates.minWithOrNull(
            compareBy<FareTransferRuleRow> { r ->
                val c = r.transferCount
                if (c == null || c < 0) Int.MAX_VALUE else c
            },
        )
    }

    private fun transferCountAllows(count: Int?, transferIndex: Int): Boolean =
        count == null || count < 0 || count >= transferIndex

    /** 缺时刻表时无法测量真实换乘时长;只拒绝非正限额(明确失效),正数宽松通过。 */
    private fun durationAllows(limitSeconds: Int?): Boolean = limitSeconds == null || limitSeconds > 0

    private fun FareProductRow.toDomain(): FareProduct = FareProduct(
        id = id,
        name = name,
        amount = amount,
        amountText = amountText,
        currency = currency,
        mediaId = mediaId,
        riderCategoryId = riderCategoryId,
    )

    private fun transferDescription(
        count: Int,
        free: Boolean?,
        type: Int?,
        durationLimitSeconds: Int?,
    ): String = buildString {
        append("换乘 $count 次")
        when (type) {
            1 -> append(" · 加收换乘产品")
            2 -> append(" · 换乘产品覆盖全程")
            else -> append(if (free == true) " · 免费" else " · 加收换乘产品")
        }
        if (durationLimitSeconds != null && durationLimitSeconds > 0) {
            append(" · 限 ${ceil(durationLimitSeconds / 60.0).toInt()} 分钟")
        }
    }

    /** 单腿报价的「可用换乘规则」摘要(UI 票价详情用)。无匹配规则 → null。 */
    private fun availableTransferSummary(legGroup: String?): String? {
        val rules = tables.transferRules.filter {
            (it.fromLegGroupId.isNullOrBlank() || it.fromLegGroupId == legGroup) &&
                (it.toLegGroupId.isNullOrBlank() || it.toLegGroupId == legGroup)
        }
        if (rules.isEmpty()) return null
        val free = rules.any { it.fareProductId == null || tables.products.firstOrNull { p -> p.id == it.fareProductId }?.amount == 0.0 }
        val maxCount = rules.mapNotNull { it.transferCount?.takeIf { c -> c >= 0 } }.maxOrNull()
        val minutes = rules.mapNotNull { it.durationLimitSeconds?.takeIf { s -> s > 0 } }.maxOrNull()
            ?.let { ceil(it / 60.0).toInt() }
        return buildString {
            append("换乘优惠")
            if (maxCount != null) append(" · 最多 $maxCount 次")
            append(if (free) " · 免费" else " · 见产品价格")
            if (minutes != null) append(" · $minutes 分钟内")
        }
    }

    companion object {
        /** 金额展示:两位小数(ISO 4217 常见精度);-0.00 归一为 0.00。 */
        fun formatAmount(value: Double): String =
            if (abs(value) < 0.000_001) {
                "0.00"
            } else {
                BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()
            }

        /** 旧 UI 的 fare 字符串(如 "2.00 CNY");无金额/币种 → null。 */
        fun legacyFareText(amountText: String?, amount: Double?, currency: String?): String? {
            val text = amountText?.takeIf { it.isNotBlank() }
                ?: amount?.let(::formatAmount)
                ?: return null
            return if (currency.isNullOrBlank()) text else "$text $currency"
        }

        /** timeframes.txt 的 HH:MM:SS 解析(空值调用方按 0/86400 处理)。 */
        fun timeframeSeconds(raw: String?): Int? {
            val v = raw?.trim().orEmpty()
            if (v.isEmpty()) return null
            return GtfsTime.seconds(v)
        }
    }
}
