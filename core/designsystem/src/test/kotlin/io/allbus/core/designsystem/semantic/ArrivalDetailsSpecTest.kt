package io.allbus.core.designsystem.semantic

import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.CarriageOccupancy
import io.allbus.core.model.Congestion
import io.allbus.core.model.Eta
import io.allbus.core.model.FrequencyInfo
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.model.WheelchairAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 到站/车辆增强规格(纯函数):全字段映射、缺省隐藏、边界钳制。 */
class ArrivalDetailsSpecTest {

    @Test
    fun `全字段_规格顺序与值`() {
        val arrival = Arrival(
            vehicleId = VehicleId("v1"),
            vehicleLabel = "K1",
            eta = Eta.In(4),
            stopsAway = 2,
            uncertaintyMinutes = 1,
            vehiclePlate = "沪A·12345",
            wheelchairAccessible = WheelchairAccessibility.ACCESSIBLE,
            occupancyPercent = 65,
            congestion = Congestion.MODERATE,
            platformCode = "P2",
            headsign = "科技园",
            tripShortName = "S1",
            delaySeconds = 120,
        )
        val specs = arrivalDetailSpecs(arrival)
        assertEquals(
            listOf(
                TransitDetailSpec.Uncertainty(3, 5),
                TransitDetailSpec.Delay(120),
                TransitDetailSpec.Platform("P2"),
                TransitDetailSpec.Headsign("科技园"),
                TransitDetailSpec.TripShortName("S1"),
                TransitDetailSpec.Plate("沪A·12345"),
                TransitDetailSpec.Wheelchair(accessible = true),
                TransitDetailSpec.OccupancyPercent(65),
                TransitDetailSpec.CongestionLevel(Congestion.MODERATE),
            ),
            specs,
        )
    }

    @Test
    fun `缺省全部隐藏`() {
        assertTrue(arrivalDetailSpecs(Arrival(eta = Eta.In(3))).isEmpty())
        // 空白字符串不产生 chip
        assertTrue(
            arrivalDetailSpecs(
                Arrival(
                    eta = Eta.In(3),
                    platformCode = " ",
                    headsign = "",
                    tripShortName = "",
                    vehiclePlate = "",
                ),
            ).isEmpty(),
        )
    }

    @Test
    fun `uncertainty_仅实时分钟且大于零_下限钳0`() {
        // AtStop 不显示区间
        assertTrue(
            arrivalDetailSpecs(Arrival(eta = Eta.AtStop, uncertaintyMinutes = 2)).none {
                it is TransitDetailSpec.Uncertainty
            },
        )
        // 0 不确定度 = 精确,不显示
        assertTrue(
            arrivalDetailSpecs(Arrival(eta = Eta.In(5), uncertaintyMinutes = 0)).none {
                it is TransitDetailSpec.Uncertainty
            },
        )
        // 下限不为负
        assertEquals(
            TransitDetailSpec.Uncertainty(0, 4),
            arrivalDetailSpecs(Arrival(eta = Eta.In(1), uncertaintyMinutes = 3))
                .filterIsInstance<TransitDetailSpec.Uncertainty>().single(),
        )
        // Scheduled/Unknown 不显示
        assertTrue(
            arrivalDetailSpecs(Arrival(eta = Eta.Unknown, uncertaintyMinutes = 2)).isEmpty(),
        )
    }

    @Test
    fun `延误零不显示_负值表示提前`() {
        assertTrue(
            arrivalDetailSpecs(Arrival(eta = Eta.In(3), delaySeconds = 0)).isEmpty(),
        )
        assertEquals(
            TransitDetailSpec.Delay(-120),
            arrivalDetailSpecs(Arrival(eta = Eta.In(3), delaySeconds = -120)).single(),
        )
    }

    @Test
    fun `无障碍UNKNOWN隐藏_拥挤度钳制`() {
        val unknown = arrivalDetailSpecs(
            Arrival(eta = Eta.In(3), wheelchairAccessible = WheelchairAccessibility.UNKNOWN),
        )
        assertTrue(unknown.isEmpty())
        assertEquals(
            TransitDetailSpec.Wheelchair(accessible = false),
            arrivalDetailSpecs(
                Arrival(eta = Eta.In(3), wheelchairAccessible = WheelchairAccessibility.NOT_ACCESSIBLE),
            ).single(),
        )
        assertEquals(
            TransitDetailSpec.OccupancyPercent(100),
            arrivalDetailSpecs(Arrival(eta = Eta.In(3), occupancyPercent = 140)).single(),
        )
    }

    @Test
    fun `车辆规格_标签车牌无障碍拥挤度路况`() {
        val vehicle = BusOnRoute(
            vehicleId = VehicleId("v1"),
            label = "K1",
            atStopSeq = 2,
            status = VehicleStatus.MOVING,
            congestion = Congestion.HEAVY,
            occupancyPercent = 72,
            licensePlate = "沪B·98765",
            wheelchairAccessible = WheelchairAccessibility.NOT_ACCESSIBLE,
            carriages = listOf(CarriageOccupancy("1", 30)),
        )
        assertEquals(
            listOf(
                TransitDetailSpec.VehicleLabel("K1"),
                TransitDetailSpec.Plate("沪B·98765"),
                TransitDetailSpec.Wheelchair(accessible = false),
                TransitDetailSpec.OccupancyPercent(72),
                TransitDetailSpec.CongestionLevel(Congestion.HEAVY),
                TransitDetailSpec.Carriage("1", 30),
            ),
            vehicleDetailSpecs(vehicle),
        )
        // 只有必填字段 → 空(零布局)
        assertTrue(
            vehicleDetailSpecs(
                BusOnRoute(vehicleId = VehicleId("v2"), atStopSeq = 0, status = VehicleStatus.AT_STOP),
            ).isEmpty(),
        )
    }

    // ── 频率制班次与多车厢(有数据才出现) ──

    @Test
    fun `频率制_headway区间与单一headway映射_chip缺省隐藏`() {
        assertEquals(
            TransitDetailSpec.Frequency(600, 600),
            arrivalDetailSpecs(
                Arrival(eta = Eta.In(3), frequency = FrequencyInfo(headwaySeconds = 600)),
            ).single(),
        )
        assertEquals(
            TransitDetailSpec.Frequency(300, 900),
            arrivalDetailSpecs(
                Arrival(
                    eta = Eta.In(3),
                    frequency = FrequencyInfo(headwayMinSeconds = 300, headwayMaxSeconds = 900),
                ),
            ).single(),
        )
        assertTrue(arrivalDetailSpecs(Arrival(eta = Eta.In(3), frequency = null)).isEmpty())
        assertTrue(
            arrivalDetailSpecs(Arrival(eta = Eta.In(3), frequency = FrequencyInfo())).isEmpty(),
        )
    }

    @Test
    fun `多车厢拥挤度映射_空列表不产生chip`() {
        val arrival = Arrival(
            eta = Eta.In(3),
            carriages = listOf(
                CarriageOccupancy("1", 30),
                CarriageOccupancy("2", null),
                CarriageOccupancy(null, 80),
            ),
        )
        assertEquals(
            listOf(
                TransitDetailSpec.Carriage("1", 30),
                TransitDetailSpec.Carriage("2", null),
                TransitDetailSpec.Carriage(null, 80),
            ),
            arrivalDetailSpecs(arrival),
        )
        assertTrue(arrivalDetailSpecs(Arrival(eta = Eta.In(3))).isEmpty())

        val vehicle = BusOnRoute(
            vehicleId = VehicleId("v1"),
            atStopSeq = 1,
            status = VehicleStatus.MOVING,
            carriages = listOf(CarriageOccupancy("1", 30)),
        )
        assertEquals(listOf(TransitDetailSpec.Carriage("1", 30)), vehicleDetailSpecs(vehicle))
    }
}
