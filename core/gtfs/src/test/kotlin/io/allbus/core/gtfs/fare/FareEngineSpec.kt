package io.allbus.core.gtfs.fare

import io.allbus.core.gtfs.time.ServiceCalendar
import io.allbus.core.model.FarePaymentMethod
import io.allbus.core.model.FareQuery
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FareEngine 纯规则测试(GTFS Fares v1/v2):v1 最便宜票价、v2 network/area/timeframe 匹配、
 * rule_priority(官方语义:最高值优先)、空字段通配、换乘免费/加收/覆盖全程、v1 回落、无数据。
 */
class FareEngineSpec {

    private val route = RouteId("R1")
    private val s1 = StopId("S1")
    private val s2 = StopId("S2")
    private val s3 = StopId("S3")

    private fun attrsAndRules(): FareTables = FareTables(
        v1Attributes = listOf(
            FareAttribute(
                fareId = "FULL",
                priceText = "2.00",
                price = 2.0,
                currency = "CNY",
                paymentMethod = 0,
                transfers = 1,
                agencyId = null,
                transferDurationSeconds = 5400,
            ),
            FareAttribute(
                fareId = "CHEAP",
                priceText = "1.50",
                price = 1.5,
                currency = "CNY",
                paymentMethod = 1,
                transfers = 0,
                agencyId = null,
                transferDurationSeconds = null,
            ),
        ),
        v1Rules = listOf(
            FareRule(fareId = "FULL", routeId = "R1"),
            FareRule(fareId = "CHEAP", routeId = "R1"),
            FareRule(fareId = "FULL", routeId = "R2"),
        ),
        presentFiles = setOf("fare_attributes.txt", "fare_rules.txt"),
    )

    @Test
    fun `v1 线路摘要取最便宜票价并带支付方式与换乘信息`() {
        val engine = FareEngine(attrsAndRules())
        val info = engine.summaryForRoute(route)
        assertNotNull(info)
        assertEquals(1.5, info!!.amount!!, 0.0001)
        assertEquals("1.50", info.amountText)
        assertEquals("CNY", info.currency)
        assertEquals(FarePaymentMethod.BEFORE_BOARDING, info.paymentMethod)
        assertEquals(0, info.transfers)

        val r2 = engine.summaryForRoute(RouteId("R2"))!!
        assertEquals(2.0, r2.amount!!, 0.0001)
        assertEquals(FarePaymentMethod.ON_BOARD, r2.paymentMethod)
        assertEquals(1, r2.transfers)
        assertEquals(90, r2.transferDurationMinutes) // 5400s 向上取整到分钟

        // 无规则命中的线路 → null
        assertNull(engine.summaryForRoute(RouteId("R9")))
    }

    @Test
    fun `v1 fare_rules 缺失时票价属性适用所有线路`() {
        val tables = FareTables(
            v1Attributes = listOf(
                FareAttribute("ANY", "3", 3.0, "CNY", 0, null, null, null),
            ),
            presentFiles = setOf("fare_attributes.txt"),
        )
        assertEquals(3.0, FareEngine(tables).summaryForRoute(RouteId("ANY-ROUTE"))!!.amount!!, 0.0001)
    }

    @Test
    fun `v1 报价回落到摘要金额`() {
        val quote = FareEngine(attrsAndRules()).quote(
            FareQuery(fromStopId = s1, toStopId = s2, routeId = route),
        )!!
        assertEquals(1.5, quote.amount!!, 0.0001)
        assertEquals("1.50", quote.amountText)
        assertEquals("CNY", quote.currency)
    }

    /** v2 基础表:网络 N1 含 R1;A1=S1、A2=S2;TG1=06:00-10:00。 */
    private fun v2Tables(): FareTables = FareTables(
        products = listOf(
            FareProductRow("P1", "单程票", null, null, "3.00", 3.0, "EUR"),
            FareProductRow("P2", "优惠票", "STUDENT", null, "1.50", 1.5, "EUR"),
            FareProductRow("T1", "换乘票", null, null, "1.00", 1.0, "EUR"),
            FareProductRow("FREE", "免费换乘", null, null, "0.00", 0.0, "EUR"),
            FareProductRow("ALL", "全程票", null, null, "4.00", 4.0, "EUR"),
        ),
        legRules = listOf(
            FareLegRuleRow(
                legGroupId = "G1",
                networkId = "N1",
                fromAreaId = "A1",
                toAreaId = "A2",
                fromTimeframeGroupId = "TG1",
                toTimeframeGroupId = null,
                fareProductId = "P1",
                rulePriority = null,
            ),
        ),
        networks = listOf(NetworkRow("N1", "城区")),
        routeNetworks = listOf(RouteNetworkRow("N1", "R1")),
        areas = listOf(AreaRow("A1", "一区"), AreaRow("A2", "二区")),
        stopAreas = listOf(StopAreaRow("A1", "S1"), StopAreaRow("A2", "S2")),
        timeframes = listOf(TimeframeRow("TG1", 6 * 3600, 10 * 3600, "WKDY")),
        riderCategories = listOf(
            RiderCategoryRow("ADULT", "成人", true, null),
            RiderCategoryRow("STUDENT", "学生", false, null),
        ),
        presentFiles = setOf("fare_products.txt", "fare_leg_rules.txt"),
    )

    @Test
    fun `v2 leg 规则按 network area timeframe 命中`() {
        val engine = FareEngine(v2Tables(), zone = ZoneId.of("UTC"))
        val at = Instant.parse("2026-07-01T07:00:00Z") // 周三 07:00
        val quote = engine.quote(FareQuery(s1, s2, route, at = at))
        assertNotNull(quote)
        assertEquals(3.0, quote!!.amount!!, 0.0001)
        assertEquals("EUR", quote.currency)
        assertEquals(1, quote.products.size)
        assertEquals("P1", quote.products.single().id)
        assertEquals("单程票", quote.products.single().name)

        // timeframe 之外 → 无匹配
        assertNull(engine.quote(FareQuery(s1, s2, route, at = Instant.parse("2026-07-01T12:00:00Z"))))
    }

    @Test
    fun `v2 timeframe 与 ServiceCalendar 联动_非运行日不命中`() {
        val calendar = ServiceCalendar.builder()
            .addService(
                id = "WKDY",
                monday = true, tuesday = true, wednesday = true, thursday = true, friday = true,
                saturday = false, sunday = false,
                start = LocalDate.of(2026, 6, 1),
                end = LocalDate.of(2026, 8, 31),
            )
            .build()
        val engine = FareEngine(v2Tables(), calendar, ZoneId.of("UTC"))
        // 2026-07-04 周六 07:00 → service 不运行
        assertNull(engine.quote(FareQuery(s1, s2, route, at = Instant.parse("2026-07-04T07:00:00Z"))))
        assertNotNull(engine.quote(FareQuery(s1, s2, route, at = Instant.parse("2026-07-03T07:00:00Z"))))
    }

    @Test
    fun `v2 rule_priority 最高值优先_空值视为0`() {
        val tables = v2Tables().copy(
            products = listOf(
                FareProductRow("P1", "基础", null, null, "3.00", 3.0, "EUR"),
                FareProductRow("P9", "优先", null, null, "9.00", 9.0, "EUR"),
            ),
            legRules = listOf(
                FareLegRuleRow(null, null, null, null, null, null, "P1", rulePriority = 0),
                FareLegRuleRow(null, null, null, null, null, null, "P9", rulePriority = 7),
            ),
        )
        val quote = FareEngine(tables).quote(FareQuery(s1, s2, route))!!
        assertEquals(9.0, quote.amount!!, 0.0001)
    }

    @Test
    fun `v2 空 network area timeframe 字段为通配`() {
        val tables = FareTables(
            products = listOf(FareProductRow("WILD", null, null, null, "2.25", 2.25, "USD")),
            legRules = listOf(
                FareLegRuleRow(null, null, null, null, null, null, "WILD", null),
            ),
            presentFiles = setOf("fare_products.txt", "fare_leg_rules.txt"),
        )
        val quote = FareEngine(tables).quote(FareQuery(s3, s1, RouteId("UNKNOWN-ROUTE")))!!
        assertEquals(2.25, quote.amount!!, 0.0001)
    }

    @Test
    fun `v2 无匹配 leg 规则且无 v1 时返回 null`() {
        val tables = v2Tables().copy(legRules = emptyList())
        assertNull(FareEngine(tables).quote(FareQuery(s1, s2, route)))
    }

    @Test
    fun `v2 无匹配规则时回落 v1`() {
        val v1 = attrsAndRules()
        val tables = v2Tables().copy(
            legRules = emptyList(), // v2 表存在但无 leg 规则可命中
            v1Attributes = v1.v1Attributes,
            v1Rules = v1.v1Rules,
        )
        val quote = FareEngine(tables).quote(FareQuery(s1, s2, route))!!
        assertEquals(1.5, quote.amount!!, 0.0001)
        assertEquals("1.50", quote.amountText)
    }

    @Test
    fun `v2 换乘规则_type0_免费换乘只收首腿票价`() {
        val tables = transferTables(
            FareTransferRuleRow(
                "G1",
                "G2",
                transferCount = 1,
                durationLimitSeconds = null,
                durationLimitType = null,
                fareTransferType = 0,
                fareProductId = null,
            ),
        )
        val quote = FareEngine(tables).quoteForLegs(
            legs = listOf(FareLeg(RouteId("R1"), s1, s2), FareLeg(RouteId("R2"), s2, s3)),
            at = null,
        )!!
        assertEquals(2.0, quote.amount!!, 0.0001)
        assertEquals(1, quote.transferCount)
        // 结构化换乘信息:免费换乘(count=1,free=true)
        assertEquals(1, quote.transferInfo!!.count)
        assertEquals(true, quote.transferInfo!!.free)
        // 免费换乘没有额外产品(只保留首腿产品)
        assertEquals(listOf("P1"), quote.products.map { it.id })
    }

    @Test
    fun `v2 换乘规则_type1_首腿加换乘产品加次腿`() {
        val tables = transferTables(
            FareTransferRuleRow("G1", "G2", 1, null, null, 1, "T1"),
        )
        val quote = FareEngine(tables).quoteForLegs(
            listOf(FareLeg(RouteId("R1"), s1, s2), FareLeg(RouteId("R2"), s2, s3)),
            at = null,
        )!!
        assertEquals(2.0 + 1.0 + 3.0, quote.amount!!, 0.0001)
        assertEquals(setOf("P1", "P2", "T1"), quote.products.map { it.id }.toSet())
    }

    @Test
    fun `v2 换乘规则_type2_换乘产品覆盖全程`() {
        val tables = transferTables(
            FareTransferRuleRow("G1", "G2", 1, null, null, 2, "ALL"),
        )
        val quote = FareEngine(tables).quoteForLegs(
            listOf(FareLeg(RouteId("R1"), s1, s2), FareLeg(RouteId("R2"), s2, s3)),
            at = null,
        )!!
        assertEquals(4.0, quote.amount!!, 0.0001)
    }

    @Test
    fun `v2 transfer_count 选择不小于当前次数的最小值`() {
        val tables = transferTables(
            listOf(
                FareTransferRuleRow("G1", "G2", 1, null, null, 0, "FREE"),
                FareTransferRuleRow("G2", "G2", 2, null, null, 0, "T1"),
            ),
        )
        val firstTransfer = FareEngine(tables).quoteForLegs(
            listOf(FareLeg(RouteId("R1"), s1, s2), FareLeg(RouteId("R2"), s2, s3)),
            at = null,
        )!!
        // 当前第 1 次换乘 → 取 transfer_count=1(免费)而不是 2(加收)
        assertEquals(2.0, firstTransfer.amount!!, 0.0001)

        // 两段换乘:第 2 次换乘时 count=1 不再适用,取 count=2
        val secondTransfer = FareEngine(tables).quoteForLegs(
            listOf(
                FareLeg(RouteId("R1"), s1, s2),
                FareLeg(RouteId("R2"), s2, s3),
                FareLeg(RouteId("R2"), s3, s1),
            ),
            at = null,
        )!!
        assertEquals(2.0 + 1.0 + 0.0, secondTransfer.amount!!, 0.0001)
    }

    @Test
    fun `v2 无换乘规则时各腿票价相加`() {
        val tables = transferTables(transferRules = emptyList())
        val quote = FareEngine(tables).quoteForLegs(
            listOf(FareLeg(RouteId("R1"), s1, s2), FareLeg(RouteId("R2"), s2, s3)),
            at = null,
        )!!
        assertEquals(5.0, quote.amount!!, 0.0001)
        assertNull(quote.transferCount)
    }

    /**
     * 官方三腿处理表(reference.md §fare_transfer_type):0 = pair1「A+AB」、pair2「S+BC」
     * (S = 已处理的前段 leg 与 transfer 总成本;type 0 的到腿产品由换乘产品覆盖,不另收)。
     * 用非零换乘产品 T1 钉公式:2.0+1.0 → S=3.0 → +1.0 = **4.0**
     * (若错误地把到腿产品也计入 pair2 会得 7.0,字面双计 S 会得 6.0)。
     */
    @Test
    fun `v2 type0三腿_官方A加AB与S加BC`() {
        val tables = transferTables(
            listOf(
                FareTransferRuleRow("G1", "G2", 1, null, null, 0, "T1"),
                FareTransferRuleRow("G2", "G1", 2, null, null, 0, "T1"),
            ),
        )
        val quote = FareEngine(tables).quoteForLegs(
            listOf(
                FareLeg(RouteId("R1"), s1, s2), // 腿 A = P1 = 2.0
                FareLeg(RouteId("R2"), s2, s3), // 腿 B = P2 = 3.0(B 产品由 AB 覆盖)
                FareLeg(RouteId("R1"), s3, s1), // 腿 C = P1 = 2.0(C 产品由 BC 覆盖)
            ),
            at = null,
        )!!
        // pair1 = A+AB = 2+1;pair2 = S+BC = 3+1
        assertEquals(2.0 + 1.0 + 1.0, quote.amount!!, 0.0001)
        assertEquals(2, quote.transferCount)
    }

    /** type 1 三腿:pair1「A+AB+B」、pair2「S+BC+C」→ 2+1+3 → S=6 → 6+1+2 = **9.0**。 */
    @Test
    fun `v2 type1三腿_官方A加AB加B与S加BC加C`() {
        val tables = transferTables(
            listOf(
                FareTransferRuleRow("G1", "G2", 1, null, null, 1, "T1"),
                FareTransferRuleRow("G2", "G1", 2, null, null, 1, "T1"),
            ),
        )
        val quote = FareEngine(tables).quoteForLegs(
            listOf(
                FareLeg(RouteId("R1"), s1, s2), // A = 2.0
                FareLeg(RouteId("R2"), s2, s3), // B = 3.0
                FareLeg(RouteId("R1"), s3, s1), // C = 2.0
            ),
            at = null,
        )!!
        assertEquals(2.0 + 1.0 + 3.0 + 1.0 + 2.0, quote.amount!!, 0.0001)
    }

    /** type 2 三腿:pair1「AB」(首腿不收)、pair2「S+BC」→ 4.0 → 4.0+4.0 = **8.0**。 */
    @Test
    fun `v2 type2三腿_首对替代首腿_后续S加BC`() {
        val tables = transferTables(
            listOf(
                FareTransferRuleRow("G1", "G2", 1, null, null, 2, "ALL"),
                FareTransferRuleRow("G2", "G1", 2, null, null, 2, "ALL"),
            ),
        )
        val quote = FareEngine(tables).quoteForLegs(
            listOf(
                FareLeg(RouteId("R1"), s1, s2),
                FareLeg(RouteId("R2"), s2, s3),
                FareLeg(RouteId("R1"), s3, s1),
            ),
            at = null,
        )!!
        assertEquals(4.0 + 4.0, quote.amount!!, 0.0001)
        assertEquals(2, quote.transferCount)
        assertTrue(quote.transferInfo!!.coversWholeJourney == true)
    }

    /** 单腿 quote 经 v1 transfers 声明结构化换乘信息(applied=false:未实际换乘)。 */
    @Test
    fun `v1 报价携带结构化换乘信息_未实际换乘`() {
        val quote = FareEngine(attrsAndRules()).quote(
            FareQuery(fromStopId = s1, toStopId = s2, routeId = RouteId("R1")),
        )!!
        // R1 命中最便宜 CHEAP(transfers=0) → 不可换乘
        assertEquals(0, quote.transferInfo!!.count)
        assertEquals(false, quote.transferInfo!!.applied)
    }

    @Test
    fun `v2 按 rider_category 与 media 选择产品变体`() {
        val tables = v2Tables().copy(
            products = listOf(
                FareProductRow("P1", "成人", "ADULT", "CARD", "3.00", 3.0, "EUR"),
                FareProductRow("P1", "学生", "STUDENT", "CARD", "1.50", 1.5, "EUR"),
                FareProductRow("P1", "现金", null, null, "4.00", 4.0, "EUR"),
            ),
            legRules = listOf(
                FareLegRuleRow(null, null, null, null, null, null, "P1", null),
            ),
        )
        val engine = FareEngine(tables)
        assertEquals(1.5, engine.selectProduct("P1", "STUDENT", "CARD")!!.amount!!, 0.0001)
        // 未指定 → 默认类别 ADULT
        assertEquals(3.0, engine.selectProduct("P1")!!.amount!!, 0.0001)
        // 指定未知类别 → 回退任意类别产品(取文件首行),不崩
        assertNotNull(engine.selectProduct("P1", "SENIOR"))
    }

    private fun transferTables(transferRules: List<FareTransferRuleRow>): FareTables = FareTables(
        products = listOf(
            FareProductRow("P1", "一程", null, null, "2.00", 2.0, "EUR"),
            FareProductRow("P2", "二程", null, null, "3.00", 3.0, "EUR"),
            FareProductRow("T1", "换乘产品", null, null, "1.00", 1.0, "EUR"),
            FareProductRow("FREE", "免费", null, null, "0.00", 0.0, "EUR"),
            FareProductRow("ALL", "全程", null, null, "4.00", 4.0, "EUR"),
        ),
        legRules = listOf(
            FareLegRuleRow("G1", "N1", null, null, null, null, "P1", null),
            FareLegRuleRow("G2", "N2", null, null, null, null, "P2", null),
        ),
        transferRules = transferRules,
        networks = listOf(NetworkRow("N1", null), NetworkRow("N2", null)),
        routeNetworks = listOf(RouteNetworkRow("N1", "R1"), RouteNetworkRow("N2", "R2")),
        presentFiles = setOf("fare_products.txt", "fare_leg_rules.txt", "fare_transfer_rules.txt"),
    )

    private fun transferTables(rule: FareTransferRuleRow): FareTables = transferTables(listOf(rule))
}
