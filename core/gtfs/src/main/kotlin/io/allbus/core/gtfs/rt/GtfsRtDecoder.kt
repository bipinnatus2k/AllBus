package io.allbus.core.gtfs.rt

import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/**
 * GTFS-Realtime 手写最小 protobuf wire 解码(docs/gtfs-native.md §7/§17):
 * 只用 varint/length-delimited/fixed32/fixed64;未知字段按 wire type 跳过;0x1F8B 魔数自动 gunzip;
 * 实体按 oneof 字段存在分类(合并 feed 与分立 feed 天然同构)。零依赖,单轮 <300ms 预算。
 *
* 字段号以官方 gtfs-realtime.proto v2.0 为准(见各 decode* 注释):
 * FeedMessage{1 header, 2 entity}; FeedHeader{1 gtfs_realtime_version, 2 incrementality, 3 timestamp, 4 feed_version};
 * FeedEntity{1 id, 2 is_deleted, 3 trip_update, 4 vehicle, 5 alert, 8 trip_modifications};
 * TripDescriptor{1 trip_id, 2 start_time, 3 start_date, 4 schedule_relationship, 5 route_id, 6 direction_id, 7 modified_trip};
 * TripUpdate{1 trip, 2 stop_time_update, 3 vehicle, 4 timestamp, 5 delay, 6 trip_properties};
 * StopTimeUpdate{1 stop_sequence, 2 arrival, 3 departure, 4 stop_id, 5 schedule_relationship,
 *   6 stop_time_properties, 7 departure_occupancy_status};
 * StopTimeProperties{1 assigned_stop_id, 2 stop_headsign, 3 pickup_type, 4 drop_off_type};
 * StopTimeEvent{1 delay, 2 time, 3 uncertainty, 4 scheduled_time};
 * TripProperties{1 trip_id, 2 start_date, 3 start_time, 4 shape_id, 5 trip_headsign, 6 trip_short_name};
 * VehiclePosition{1 trip, 2 position, 3 current_stop_sequence, 4 current_status, 5 timestamp, 6 congestion_level,
 *   7 stop_id, 8 vehicle, 9 occupancy_status, 10 occupancy_percentage, 11 multi_carriage_details};
 * Position{1 latitude(float), 2 longitude(float), 3 bearing(float), 4 odometer(double), 5 speed(float)};
 * CarriageDetails{1 id, 2 label, 3 occupancy_status, 4 occupancy_percentage, 5 carriage_sequence};
 * VehicleDescriptor{1 id, 2 label, 3 license_plate, 4 wheelchair_accessible};
 * EntitySelector{1 agency_id, 2 route_id, 3 route_type, 4 trip, 5 stop_id, 6 direction_id};
 * Alert{1/2/3 active/communication/impact_period, 5 informed_entity, 6 cause, 7 effect, 8 url,
 *   10 header_text, 11 description_text, 12 tts_header_text, 13 tts_description_text,
 *   14 severity_level, 15 image(TranslatedImage), 16 image_alternative_text,
 *   17 cause_detail, 18 effect_detail};
 * TranslatedString{1 translation{1 text, 2 language}};TranslatedImage 同构(translation.text=URL)。
 * TripModifications{1 selected_trips, 2 start_times, 3 service_dates, 4 modifications};
 * SelectedTrips{1 trip_ids, 2 shape_id};
 * Modification{1 start_stop_selector, 2 end_stop_selector, 3 propagated_modification_delay,
 *   4 replacement_stops, 5 service_alert_id, 6 last_modified_time};
 * StopSelector{1 stop_sequence, 2 stop_id}; ReplacementStop{1 travel_time_to_stop, 2 stop_id}。
 */
object GtfsRtDecoder {

    fun decode(body: ByteArray): TransitOutcome<RtFeed> = try {
        TransitOutcome.Ok(Parser(body).parseFeed())
    } catch (e: Exception) {
        TransitOutcome.Err(TransitError.Parse("GTFS-RT 解码失败: ${e.message ?: e.javaClass.simpleName}"))
    }
}

private class CorruptException(message: String) : RuntimeException(message)

/** 单次解码的游标状态(实例封闭,object 无共享可变态)。 */
@Suppress("TooManyFunctions") // wire 解码按消息类型逐函数展开,字段号可读性优先
private class Parser(val bytes: ByteArray) {
    fun parseFeed(): RtFeed {
        val data = if (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
            GZIPInputStream(ByteArrayInputStream(bytes)).readBytes()
        } else {
            bytes
        }
        var headerTimestampMs: Long? = null
        var headerVersion: String? = null
        var incrementalityRaw: Int? = null
        var feedVersion: String? = null
        val vehicles = ArrayList<RtVehicle>()
        val tripUpdates = ArrayList<RtTripUpdate>()
        val alerts = ArrayList<RtAlert>()
        val tripModifications = ArrayList<RtTripModifications>()
        var unknownEntities = 0
        var deletedEntities = 0
        var sawField = false
        fields(data) { field, wire, _, payload ->
            sawField = true
            when (field) {
                1 -> if (wire == 2) {
                    val h = decodeHeader(payload)
                    headerVersion = h.version
                    incrementalityRaw = h.incrementality
                    headerTimestampMs = h.timestampMs
                    feedVersion = h.feedVersion
                }
                2 -> if (wire == 2) {
                    val entity = decodeEntity(payload)
                    if (entity.deleted) {
                        deletedEntities++
                    } else {
                        when {
                            entity.vehicle != null -> vehicles.add(entity.vehicle)
                            entity.tripUpdate != null -> tripUpdates.add(entity.tripUpdate)
                            entity.alert != null -> alerts.add(entity.alert)
                            entity.tripModifications != null -> tripModifications.add(entity.tripModifications)
                            else -> unknownEntities++
                        }
                    }
                }
            }
        }
        if (!sawField && data.isNotEmpty()) throw CorruptException("字节流不含任何字段")
        return RtFeed(
            headerTimestampMs = headerTimestampMs,
            vehicles = vehicles,
            tripUpdates = tripUpdates,
            alerts = alerts,
            unknownEntities = unknownEntities,
            headerVersion = headerVersion,
            incrementalityRaw = incrementalityRaw,
            feedVersion = feedVersion,
            deletedEntities = deletedEntities,
            tripModifications = tripModifications,
        )
    }

    // ── wire 基元 ──

    private fun readVarint(bytes: ByteArray, p: IntRef): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (p.value >= bytes.size) throw CorruptException("varint 越界")
            val b = bytes[p.value++].toInt()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 63) throw CorruptException("varint 过长")
        }
        return result
    }

    /**
     * 遍历消息字段;wire 0 → value,wire 2 → payload,
     * wire 1/5 → 8/4 字节原始小端 payload(float/double 由调用方解释);其余 wire 类型原地跳过。
     */
    private fun fields(
        bytes: ByteArray,
        onField: (field: Int, wire: Int, value: Long, payload: ByteArray) -> Unit,
    ) {
        val ref = IntRef(0)
        while (ref.value < bytes.size) {
            val tag = readVarint(bytes, ref)
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7).toInt()
            when (wire) {
                0 -> {
                    val v = readVarint(bytes, ref)
                    onField(field, wire, v, emptyBytes)
                }
                2 -> {
                    val len = readVarint(bytes, ref)
                    if (len < 0 || ref.value + len > bytes.size) throw CorruptException("payload 越界")
                    val payload = bytes.copyOfRange(ref.value, ref.value + len.toInt())
                    ref.value += len.toInt()
                    onField(field, wire, 0, payload)
                }
                1 -> {
                    if (ref.value + 8 > bytes.size) throw CorruptException("fixed64 越界")
                    val payload = bytes.copyOfRange(ref.value, ref.value + 8)
                    ref.value += 8
                    onField(field, wire, 0, payload)
                }
                5 -> {
                    if (ref.value + 4 > bytes.size) throw CorruptException("fixed32 越界")
                    val payload = bytes.copyOfRange(ref.value, ref.value + 4)
                    ref.value += 4
                    onField(field, wire, 0, payload)
                }
                else -> throw CorruptException("未知 wire type: $wire")
            }
        }
    }

    private val emptyBytes = ByteArray(0)

    private fun floatLE(bytes: ByteArray): Float {
        if (bytes.size < 4) throw CorruptException("fixed32 长度不符")
        val bits = (bytes[0].toInt() and 0xFF) or
            ((bytes[1].toInt() and 0xFF) shl 8) or
            ((bytes[2].toInt() and 0xFF) shl 16) or
            ((bytes[3].toInt() and 0xFF) shl 24)
        return Float.fromBits(bits)
    }

    private fun doubleLE(bytes: ByteArray): Double {
        if (bytes.size < 8) throw CorruptException("fixed64 长度不符")
        var bits = 0L
        for (i in 0 until 8) bits = bits or ((bytes[i].toLong() and 0xFF) shl (i * 8))
        return Double.fromBits(bits)
    }

    // ── 消息级解码 ──

    private class HeaderValues(
        val version: String?,
        val incrementality: Int?,
        val timestampMs: Long?,
        val feedVersion: String?,
    )

    private fun decodeHeader(bytes: ByteArray): HeaderValues {
        var version: String? = null
        var incrementality: Int? = null
        var timestampMs: Long? = null
        var feedVersion: String? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) version = String(p, Charsets.UTF_8) // gtfs_realtime_version
                2 -> if (w == 0) incrementality = v.toInt()
                3 -> if (w == 0) timestampMs = v * 1000
                4 -> if (w == 2) feedVersion = String(p, Charsets.UTF_8) // feed_version
            }
        }
        return HeaderValues(version, incrementality, timestampMs, feedVersion)
    }

    private class EntityResult(
        val vehicle: RtVehicle?,
        val tripUpdate: RtTripUpdate?,
        val alert: RtAlert?,
        val deleted: Boolean,
        val tripModifications: RtTripModifications?,
    )

    private fun decodeEntity(entity: ByteArray): EntityResult {
        var id: String? = null
        var deleted = false
        var vehicle: RtVehicle? = null
        var tripUpdate: RtTripUpdate? = null
        var alert: RtAlert? = null
        var tripModifications: RtTripModifications? = null
        fields(entity) { field, wire, value, payload ->
            when (field) {
                1 -> if (wire == 2) id = String(payload, Charsets.UTF_8)
                2 -> if (wire == 0) deleted = value != 0L // is_deleted
                3 -> if (wire == 2) tripUpdate = decodeTripUpdate(payload)
                4 -> if (wire == 2) vehicle = decodeVehicle(payload)
                5 -> if (wire == 2) alert = decodeAlert(id, payload)
                8 -> if (wire == 2) tripModifications = decodeTripModifications(payload) // trip_modifications
            }
        }
        return EntityResult(vehicle, tripUpdate, alert, deleted, tripModifications)
    }

    private fun decodeTrip(bytes: ByteArray): RtTrip {
        var tripId: String? = null
        var routeId: String? = null
        var startTime: String? = null
        var startDate: String? = null
        var dir: Int? = null
        var rel: Int? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) tripId = String(p, Charsets.UTF_8)
                2 -> if (w == 2) startTime = String(p, Charsets.UTF_8)
                3 -> if (w == 2) startDate = String(p, Charsets.UTF_8)
                4 -> if (w == 0) rel = v.toInt() // schedule_relationship
                // 7 modified_trip:实验性消息,当前无领域消费者 → 安全跳过并由 fields 消费字节
                5 -> if (w == 2) routeId = String(p, Charsets.UTF_8)
                6 -> if (w == 0) dir = v.toInt() // direction_id
            }
        }
        return RtTrip(tripId, routeId, dir, rel, startTime = startTime, startDate = startDate)
    }

    private fun decodeVehicleDescriptor(bytes: ByteArray): RtVehicleDescriptor {
        var id: String? = null
        var label: String? = null
        var plate: String? = null
        var wheelchair: Int? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) id = String(p, Charsets.UTF_8)
                2 -> if (w == 2) label = String(p, Charsets.UTF_8)
                3 -> if (w == 2) plate = String(p, Charsets.UTF_8) // license_plate
                4 -> if (w == 0) wheelchair = v.toInt() // wheelchair_accessible
            }
        }
        return RtVehicleDescriptor(id, label, plate, wheelchair)
    }

    private fun decodePosition(bytes: ByteArray): RtPosition? {
        var lat: Float? = null
        var lon: Float? = null
        var bearing: Float? = null
        var odometer: Double? = null
        var speed: Float? = null
        fields(bytes) { f, w, _, p ->
            when (f) {
                1 -> if (w == 5) lat = floatLE(p)
                2 -> if (w == 5) lon = floatLE(p)
                3 -> if (w == 5) bearing = floatLE(p)
                4 -> if (w == 1) odometer = doubleLE(p)
                5 -> if (w == 5) speed = floatLE(p)
            }
        }
        val latitude = lat ?: return null
        val longitude = lon ?: return null
        // Position 的 lat/lon 是 required;非法坐标(未填的 0 以外 NaN/越界)视为无坐标
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        if (latitude !in -90f..90f || longitude !in -180f..180f) return null
        return RtPosition(latitude, longitude, bearing, odometer, speed)
    }

    private fun decodeCarriage(bytes: ByteArray): RtCarriage {
        var label: String? = null
        var percent: Int? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                2 -> if (w == 2) label = String(p, Charsets.UTF_8)
                3 -> if (w == 0) Unit // occupancy_status 枚举:领域只用百分比
                4 -> if (w == 0) percent = v.toInt() // occupancy_percentage
                5 -> if (w == 0) Unit // carriage_sequence
            }
        }
        return RtCarriage(label, percent?.takeIf { it in 0..100 })
    }

    @Suppress("CyclomaticComplexMethod") // Protobuf 字段分派
    private fun decodeVehicle(bytes: ByteArray): RtVehicle {
        var trip: RtTrip? = null
        var descriptor: RtVehicleDescriptor? = null
        var seq: Int? = null
        var status: Int? = null
        var occ: Int? = null
        var tsMs: Long? = null
        var stopId: String? = null
        var position: RtPosition? = null
        var congestion: Int? = null
        var occupancyPercent: Int? = null
        val carriages = ArrayList<RtCarriage>()
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) trip = decodeTrip(p)
                2 -> if (w == 2) position = decodePosition(p)
                3 -> if (w == 0) seq = v.toInt()
                4 -> if (w == 0) status = v.toInt()
                5 -> if (w == 0) tsMs = v * 1000
                6 -> if (w == 0) congestion = v.toInt() // congestion_level
                7 -> if (w == 2) stopId = String(p, Charsets.UTF_8)
                8 -> if (w == 2) descriptor = decodeVehicleDescriptor(p)
                9 -> if (w == 0) occ = v.toInt()
                10 -> if (w == 0) occupancyPercent = v.toInt() // occupancy_percentage
                11 -> if (w == 2) carriages.add(decodeCarriage(p))
            }
        }
        return RtVehicle(
            trip = trip,
            vehicleId = descriptor?.vehicleId,
            vehicleLabel = descriptor?.vehicleLabel,
            currentStopSeq = seq,
            statusRaw = status,
            occupancyRaw = occ,
            timestampMs = tsMs,
            licensePlate = descriptor?.licensePlate,
            wheelchairRaw = descriptor?.wheelchairRaw,
            stopId = stopId,
            position = position,
            congestionRaw = congestion,
            occupancyPercent = occupancyPercent,
            carriages = carriages,
        )
    }

    private class EventValues(
        val delay: Int?,
        val timeMs: Long?,
        val uncertaintySec: Int?,
        val scheduledMs: Long?,
    )

    private fun decodeStopTimeEvent(bytes: ByteArray): EventValues {
        var delay: Int? = null
        var timeMs: Long? = null
        var uncertainty: Int? = null
        var scheduledMs: Long? = null
        fields(bytes) { f, w, v, _ ->
            when (f) {
                1 -> if (w == 0) delay = v.toInt() // int32 负数:10 字节 varint,按 Long 读再截断
                2 -> if (w == 0) timeMs = v * 1000
                3 -> if (w == 0) uncertainty = v.toInt() // 秒
                4 -> if (w == 0) scheduledMs = v * 1000 // scheduled_time
            }
        }
        return EventValues(delay, timeMs, uncertainty, scheduledMs)
    }

    private fun decodeTripProperties(bytes: ByteArray): RtTripProperties {
        var tripId: String? = null
        var startDate: String? = null
        var startTime: String? = null
        var shapeId: String? = null
        var headsign: String? = null
        var shortName: String? = null
        fields(bytes) { f, w, _, p ->
            when (f) {
                1 -> if (w == 2) tripId = String(p, Charsets.UTF_8)
                2 -> if (w == 2) startDate = String(p, Charsets.UTF_8)
                3 -> if (w == 2) startTime = String(p, Charsets.UTF_8)
                4 -> if (w == 2) shapeId = String(p, Charsets.UTF_8)
                5 -> if (w == 2) headsign = String(p, Charsets.UTF_8) // trip_headsign
                6 -> if (w == 2) shortName = String(p, Charsets.UTF_8) // trip_short_name
            }
        }
        return RtTripProperties(tripId, startDate, startTime, shapeId, headsign, shortName)
    }

    private class StopTimePropertiesValues(
        val assignedStopId: String?,
        val stopHeadsign: String?,
        val pickupType: Int?,
        val dropOffType: Int?,
    )

    private fun decodeStopTimeProperties(bytes: ByteArray): StopTimePropertiesValues {
        var assignedStopId: String? = null
        var headsign: String? = null
        var pickup: Int? = null
        var dropOff: Int? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) assignedStopId = String(p, Charsets.UTF_8)
                2 -> if (w == 2) headsign = String(p, Charsets.UTF_8) // stop_headsign
                3 -> if (w == 0) pickup = v.toInt() // pickup_type
                4 -> if (w == 0) dropOff = v.toInt() // drop_off_type
            }
        }
        return StopTimePropertiesValues(assignedStopId, headsign, pickup, dropOff)
    }

    private fun decodeStopTimeUpdate(bytes: ByteArray): RtStopTime {
        var seq: Int? = null
        var stopId: String? = null
        var arr: EventValues? = null
        var dep: EventValues? = null
        var rel: Int? = null
        var props: StopTimePropertiesValues? = null
        var departureOccupancy: Int? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 0) seq = v.toInt()
                2 -> if (w == 2) arr = decodeStopTimeEvent(p) // arrival
                3 -> if (w == 2) dep = decodeStopTimeEvent(p) // departure
                4 -> if (w == 2) stopId = String(p, Charsets.UTF_8)
                5 -> if (w == 0) rel = v.toInt()
                6 -> if (w == 2) props = decodeStopTimeProperties(p)
                7 -> if (w == 0) departureOccupancy = v.toInt() // departure_occupancy_status
            }
        }
        return RtStopTime(
            stopSequence = seq,
            stopId = stopId,
            arrivalTimeMs = arr?.timeMs,
            departureTimeMs = dep?.timeMs,
            arrivalDelaySec = arr?.delay,
            departureDelaySec = dep?.delay,
            scheduleRelationshipRaw = rel,
            arrivalUncertaintySec = arr?.uncertaintySec,
            departureUncertaintySec = dep?.uncertaintySec,
            scheduledArrivalTimeMs = arr?.scheduledMs,
            scheduledDepartureTimeMs = dep?.scheduledMs,
            assignedStopId = props?.assignedStopId,
            stopHeadsign = props?.stopHeadsign,
            pickupTypeRaw = props?.pickupType,
            dropOffTypeRaw = props?.dropOffType,
            departureOccupancyRaw = departureOccupancy,
        )
    }

    private fun decodeTripUpdate(bytes: ByteArray): RtTripUpdate {
        var trip: RtTrip? = null
        var delay: Int? = null
        var tsMs: Long? = null
        var vehicle: RtVehicleDescriptor? = null
        var tripProperties: RtTripProperties? = null
        val stopTimes = ArrayList<RtStopTime>()
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) trip = decodeTrip(p)
                2 -> if (w == 2) stopTimes.add(decodeStopTimeUpdate(p))
                3 -> if (w == 2) vehicle = decodeVehicleDescriptor(p)
                4 -> if (w == 0) tsMs = v * 1000
                5 -> if (w == 0) delay = v.toInt()
                6 -> if (w == 2) tripProperties = decodeTripProperties(p)
            }
        }
        return RtTripUpdate(trip, delay, tsMs, stopTimes, vehicle = vehicle, tripProperties = tripProperties)
    }

    private fun decodeTranslated(bytes: ByteArray): String? {
        // TranslatedString{1 translation{1 text, 2 language}}:优先 zh,其次 en,取首个非空
        val texts = ArrayList<Pair<String?, String?>>() // (text, language)
        fields(bytes) { f, w, _, p ->
            if (f == 1 && w == 2) {
                var text: String? = null
                var lang: String? = null
                fields(p) { tf, tw, _, tp ->
                    when (tf) {
                        1 -> if (tw == 2) text = String(tp, Charsets.UTF_8)
                        2 -> if (tw == 2) lang = String(tp, Charsets.UTF_8)
                    }
                }
                texts.add(text to lang)
            }
        }
        val zh = texts.firstOrNull { it.second?.startsWith("zh") == true && it.first != null }
        val en = texts.firstOrNull { it.second == "en" && it.first != null }
        return zh?.first ?: en?.first ?: texts.firstOrNull()?.first
    }

    /** TranslatedImage 与 TranslatedString 同构:取第一个 translation.text(即首个 localized_image URL)。 */
    private fun decodeFirstTranslatedText(bytes: ByteArray): String? {
        var first: String? = null
        fields(bytes) { f, w, _, p ->
            if (f == 1 && w == 2 && first == null) {
                fields(p) { tf, tw, _, tp ->
                    if (tf == 1 && tw == 2 && first == null) first = String(tp, Charsets.UTF_8)
                }
            }
        }
        return first
    }

    private fun decodeTimeRange(bytes: ByteArray): RtTimeRange {
        var startMs: Long? = null
        var endMs: Long? = null
        fields(bytes) { f, w, v, _ ->
            when (f) {
                1 -> if (w == 0) startMs = v * 1000
                2 -> if (w == 0) endMs = v * 1000
            }
        }
        return RtTimeRange(startMs, endMs)
    }

    private fun decodeEntitySelector(bytes: ByteArray): RtEntitySelector {
        var agencyId: String? = null
        var routeId: String? = null
        var routeType: Int? = null
        var trip: RtTrip? = null
        var stopId: String? = null
        var directionId: Int? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) agencyId = String(p, Charsets.UTF_8)
                2 -> if (w == 2) routeId = String(p, Charsets.UTF_8)
                3 -> if (w == 0) routeType = v.toInt()
                4 -> if (w == 2) trip = decodeTrip(p)
                5 -> if (w == 2) stopId = String(p, Charsets.UTF_8)
                6 -> if (w == 0) directionId = v.toInt()
            }
        }
        return RtEntitySelector(agencyId, routeId, routeType, trip, stopId, directionId)
    }

    // ── TripModifications(FeedEntity field 8) ──

    private fun decodeSelectedTrips(bytes: ByteArray): RtSelectedTrips {
        val tripIds = ArrayList<String>()
        var shapeId: String? = null
        fields(bytes) { f, w, _, p ->
            when (f) {
                1 -> if (w == 2) tripIds.add(String(p, Charsets.UTF_8)) // trip_ids(repeated)
                2 -> if (w == 2) shapeId = String(p, Charsets.UTF_8) // shape_id
            }
        }
        return RtSelectedTrips(tripIds, shapeId)
    }

    private fun decodeStopSelector(bytes: ByteArray): RtStopSelector {
        var stopSequence: Int? = null
        var stopId: String? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 0) stopSequence = v.toInt() // stop_sequence
                2 -> if (w == 2) stopId = String(p, Charsets.UTF_8) // stop_id
            }
        }
        return RtStopSelector(stopSequence, stopId)
    }

    private fun decodeReplacementStop(bytes: ByteArray): RtReplacementStop {
        var travelTime: Int? = null
        var stopId: String? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 0) travelTime = v.toInt() // travel_time_to_stop(int32)
                2 -> if (w == 2) stopId = String(p, Charsets.UTF_8) // stop_id
            }
        }
        return RtReplacementStop(travelTime, stopId)
    }

    private fun decodeModification(bytes: ByteArray): RtModification {
        var start: RtStopSelector? = null
        var end: RtStopSelector? = null
        var propagatedDelay: Int? = null
        var serviceAlertId: String? = null
        var lastModifiedMs: Long? = null
        val replacementStops = ArrayList<RtReplacementStop>()
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) start = decodeStopSelector(p)
                2 -> if (w == 2) end = decodeStopSelector(p)
                3 -> if (w == 0) propagatedDelay = v.toInt() // int32,负值 → 10 字节 varint 截断
                4 -> if (w == 2) replacementStops.add(decodeReplacementStop(p))
                5 -> if (w == 2) serviceAlertId = String(p, Charsets.UTF_8)
                6 -> if (w == 0) lastModifiedMs = v * 1000 // epoch 秒 → 毫秒
            }
        }
        return RtModification(start, end, propagatedDelay, replacementStops, serviceAlertId, lastModifiedMs)
    }

    private fun decodeTripModifications(bytes: ByteArray): RtTripModifications {
        val selectedTrips = ArrayList<RtSelectedTrips>()
        val startTimes = ArrayList<String>()
        val serviceDates = ArrayList<String>()
        val modifications = ArrayList<RtModification>()
        fields(bytes) { f, w, _, p ->
            when (f) {
                1 -> if (w == 2) selectedTrips.add(decodeSelectedTrips(p)) // selected_trips
                2 -> if (w == 2) startTimes.add(String(p, Charsets.UTF_8)) // start_times(repeated)
                3 -> if (w == 2) serviceDates.add(String(p, Charsets.UTF_8)) // service_dates(repeated)
                4 -> if (w == 2) modifications.add(decodeModification(p)) // modifications
            }
        }
        return RtTripModifications(selectedTrips, startTimes, serviceDates, modifications)
    }

    @Suppress("CyclomaticComplexMethod") // Alert protobuf 字段分派
    private fun decodeAlert(entityId: String?, bytes: ByteArray): RtAlert {
        var title: String? = null
        var body: String? = null
        var severity: Int? = null
        var cause: Int? = null
        var effect: Int? = null
        var url: String? = null
        var ttsHeader: String? = null
        var ttsDescription: String? = null
        var imageUrl: String? = null
        var imageAlt: String? = null
        var causeDetail: String? = null
        var effectDetail: String? = null
        val activePeriods = ArrayList<RtTimeRange>()
        val communicationPeriods = ArrayList<RtTimeRange>()
        val impactPeriods = ArrayList<RtTimeRange>()
        val informedEntities = ArrayList<RtEntitySelector>()
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) activePeriods.add(decodeTimeRange(p))
                2 -> if (w == 2) communicationPeriods.add(decodeTimeRange(p))
                3 -> if (w == 2) impactPeriods.add(decodeTimeRange(p))
                5 -> if (w == 2) informedEntities.add(decodeEntitySelector(p))
                6 -> if (w == 0) cause = v.toInt()
                7 -> if (w == 0) effect = v.toInt()
                8 -> if (w == 2) url = decodeTranslated(p)
                10 -> if (w == 2) title = decodeTranslated(p)
                11 -> if (w == 2) body = decodeTranslated(p)
                12 -> if (w == 2) ttsHeader = decodeTranslated(p)
                13 -> if (w == 2) ttsDescription = decodeTranslated(p)
                14 -> if (w == 0) severity = v.toInt()
                15 -> if (w == 2) imageUrl = decodeFirstTranslatedText(p)
                16 -> if (w == 2) imageAlt = decodeTranslated(p)
                17 -> if (w == 2) causeDetail = decodeTranslated(p)
                18 -> if (w == 2) effectDetail = decodeTranslated(p)
            }
        }
        // 兼容投影:旧调用方只读首个 active_period
        val firstActive = activePeriods.firstOrNull()
        return RtAlert(
            id = entityId ?: "",
            title = title,
            body = body,
            activeStartMs = firstActive?.startMs,
            activeEndMs = firstActive?.endMs,
            severityRaw = severity,
            activePeriods = activePeriods,
            communicationPeriods = communicationPeriods,
            impactPeriods = impactPeriods,
            informedEntities = informedEntities,
            causeRaw = cause,
            effectRaw = effect,
            url = url,
            ttsHeader = ttsHeader,
            ttsDescription = ttsDescription,
            imageUrl = imageUrl,
            imageAlt = imageAlt,
            causeDetail = causeDetail,
            effectDetail = effectDetail,
        )
    }
}

private class IntRef(var value: Int)
