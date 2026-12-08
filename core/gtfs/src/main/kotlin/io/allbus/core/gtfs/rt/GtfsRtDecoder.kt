package io.allbus.core.gtfs.rt

import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/**
 * GTFS-Realtime 手写最小 protobuf wire 解码(docs/gtfs-native.md §7/§17):
 * 只用 varint/length-delimited;未知字段按 wire type 跳过;0x1F8B 魔数自动 gunzip;
 * 实体按 oneof 字段存在分类(合并 feed 与分立 feed 天然同构)。零依赖,单轮 <300ms 预算。
 *
 * 字段号以官方 gtfs-realtime.proto v2 为准(见各 decode* 注释):
 * FeedMessage{1 header, 2 entity}; FeedHeader{3 timestamp};
 * FeedEntity{1 id, 3 trip_update, 4 vehicle, 5 alert};
 * TripDescriptor{1 trip_id, 2 start_time, 3 start_date, 4 schedule_relationship, 5 route_id, 6 direction_id};
 * VehiclePosition{1 trip, 3 current_stop_sequence, 4 current_status, 5 timestamp, 8 vehicle, 9 occupancy_status};
 * VehicleDescriptor{1 id, 2 label};
 * TripUpdate{1 trip, 2 stop_time_update, 3 vehicle, 4 timestamp, 5 delay};
 * StopTimeUpdate{1 stop_sequence, 2 arrival, 3 departure, 4 stop_id, 5 schedule_relationship};
 * StopTimeEvent{1 delay, 2 time};
 * EntitySelector{1 agency_id, 2 route_id, 3 route_type, 4 trip, 5 stop_id, 6 direction_id};
 * Alert{1/2/3 active/communication/impact_period, 5 informed_entity, 6 cause, 7 effect, 8 url,
 *       10 header_text, 11 description_text, 12 tts_header_text, 13 tts_description_text,
 *       14 severity_level, 15 image(TranslatedImage), 16 image_alternative_text,
 *       17 cause_detail, 18 effect_detail};
 * TranslatedString{1 translation{1 text, 2 language}};TranslatedImage 同构(translation.text=URL)。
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
private class Parser(val bytes: ByteArray) {
    fun parseFeed(): RtFeed {
        val data = if (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
            GZIPInputStream(ByteArrayInputStream(bytes)).readBytes()
        } else {
            bytes
        }
        var headerTimestampMs: Long? = null
        val vehicles = ArrayList<RtVehicle>()
        val tripUpdates = ArrayList<RtTripUpdate>()
        val alerts = ArrayList<RtAlert>()
        var unknownEntities = 0
        var sawField = false
        fields(data) { field, wire, value, payload ->
            sawField = true
            when (field) {
                1 -> if (wire == 2) {
                    fields(payload) { hf, hw, hv, _ ->
                        if (hf == 3 && hw == 0) headerTimestampMs = hv * 1000
                    }
                }
                2 -> if (wire == 2) {
                    val entity = decodeEntity(payload)
                    when {
                        entity.vehicle != null -> vehicles.add(entity.vehicle)
                        entity.tripUpdate != null -> tripUpdates.add(entity.tripUpdate)
                        entity.alert != null -> alerts.add(entity.alert)
                        else -> unknownEntities++
                    }
                }
            }
        }
        if (!sawField && data.isNotEmpty()) throw CorruptException("字节流不含任何字段")
        return RtFeed(headerTimestampMs, vehicles, tripUpdates, alerts, unknownEntities)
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

    /** 遍历消息字段;wire 0 → value,wire 2 → payload;其余 wire 类型原地跳过。 */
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
                1 -> ref.value += 8
                5 -> ref.value += 4
                else -> throw CorruptException("未知 wire type: $wire")
            }
        }
    }

    private val emptyBytes = ByteArray(0)

    // ── 消息级解码 ──

    private class EntityResult(val vehicle: RtVehicle?, val tripUpdate: RtTripUpdate?, val alert: RtAlert?)

    private fun decodeEntity(entity: ByteArray): EntityResult {
        var id: String? = null
        var vehicle: RtVehicle? = null
        var tripUpdate: RtTripUpdate? = null
        var alert: RtAlert? = null
        fields(entity) { field, wire, _, payload ->
            when (field) {
                1 -> if (wire == 2) id = String(payload, Charsets.UTF_8)
                3 -> if (wire == 2) tripUpdate = decodeTripUpdate(payload)
                4 -> if (wire == 2) vehicle = decodeVehicle(payload)
                5 -> if (wire == 2) alert = decodeAlert(id, payload)
            }
        }
        return EntityResult(vehicle, tripUpdate, alert)
    }

    private fun decodeTrip(bytes: ByteArray): RtTrip {
        var tripId: String? = null
        var routeId: String? = null
        var dir: Int? = null
        var rel: Int? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) tripId = String(p, Charsets.UTF_8)
                4 -> if (w == 0) rel = v.toInt() // schedule_relationship
                5 -> if (w == 2) routeId = String(p, Charsets.UTF_8)
                6 -> if (w == 0) dir = v.toInt() // direction_id
            }
        }
        return RtTrip(tripId, routeId, dir, rel)
    }

    private fun decodeVehicle(bytes: ByteArray): RtVehicle {
        var trip: RtTrip? = null
        var vehicleId: String? = null
        var label: String? = null
        var seq: Int? = null
        var status: Int? = null
        var occ: Int? = null
        var tsMs: Long? = null
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) trip = decodeTrip(p)
                3 -> if (w == 0) seq = v.toInt()
                4 -> if (w == 0) status = v.toInt()
                5 -> if (w == 0) tsMs = v * 1000
                8 -> if (w == 2) {
                    fields(p) { vf, vw, _, vp ->
                        when (vf) {
                            1 -> if (vw == 2) vehicleId = String(vp, Charsets.UTF_8)
                            2 -> if (vw == 2) label = String(vp, Charsets.UTF_8)
                        }
                    }
                }
                9 -> if (w == 0) occ = v.toInt()
            }
        }
        return RtVehicle(trip, vehicleId, label, seq, status, occ, tsMs)
    }

    private fun decodeStopTimeEvent(bytes: ByteArray): Pair<Int?, Long?> {
        var delay: Int? = null
        var timeMs: Long? = null
        fields(bytes) { f, w, v, _ ->
            when (f) {
                1 -> if (w == 0) delay = v.toInt() // int32 负数:10 字节 varint,按 Long 读再截断
                2 -> if (w == 0) timeMs = v * 1000
            }
        }
        return delay to timeMs
    }

    @Suppress("CyclomaticComplexMethod") // Protobuf 字段分派
    private fun decodeTripUpdate(bytes: ByteArray): RtTripUpdate {
        var trip: RtTrip? = null
        var delay: Int? = null
        var tsMs: Long? = null
        val stopTimes = ArrayList<RtStopTime>()
        fields(bytes) { f, w, v, p ->
            when (f) {
                1 -> if (w == 2) trip = decodeTrip(p)
                2 -> if (w == 2) {
                    var seq: Int? = null
                    var stopId: String? = null
                    var arrD: Int? = null
                    var arrT: Long? = null
                    var depD: Int? = null
                    var depT: Long? = null
                    var rel: Int? = null
                    fields(p) { sf, sw, sv, sp ->
                        when (sf) {
                            1 -> if (sw == 0) seq = sv.toInt()
                            2 -> if (sw == 2) {
                                decodeStopTimeEvent(sp).let { (d, t) ->
                                    arrD = d
                                    arrT = t
                                }
                            }
                            3 -> if (sw == 2) {
                                decodeStopTimeEvent(sp).let { (d, t) ->
                                    depD = d
                                    depT = t
                                }
                            }
                            4 -> if (sw == 2) stopId = String(sp, Charsets.UTF_8)
                            5 -> if (sw == 0) rel = sv.toInt()
                        }
                    }
                    stopTimes.add(RtStopTime(seq, stopId, arrT, depT, arrD, depD, rel))
                }
                4 -> if (w == 0) tsMs = v * 1000
                5 -> if (w == 0) delay = v.toInt()
            }
        }
        return RtTripUpdate(trip, delay, tsMs, stopTimes)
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
