package io.allbus.core.backend

import io.allbus.core.model.Capability
import io.allbus.core.model.GeoBounds
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * plugin.json → [BackendManifest] 解析与校验(docs/plugin-authoring.md §2)。
 * 未知能力名剔除;已知能力全无 → 解析失败(宿主无法派发任何 op);
 * 未知 settings kind 剔除;net 白名单保留 glob 原文。
 */
class PluginManifestParser {

    @Suppress("CyclomaticComplexMethod") // 协议字段逐项校验,复杂度来自完整性要求
    fun parse(raw: JsonObject): TransitOutcome<BackendManifest> = runCatching {
        val id = raw.str("id") ?: throw IllegalArgumentException("缺少 id")
        // 首字符必须是字母/数字/下划线:拒绝 "."、".."、前导点/横线,防止安装目录逃逸
        if (!id.matches(Regex("[A-Za-z0-9_][A-Za-z0-9._-]*"))) {
            throw IllegalArgumentException("id 含非法字符: $id")
        }
        val name = raw.str("name") ?: throw IllegalArgumentException("缺少 name")
        val version = raw.str("version") ?: throw IllegalArgumentException("缺少 version")
        val protocol = raw.str("protocol") ?: throw IllegalArgumentException("缺少 protocol")

        // 协议族派生 engine(docs/gtfs-native.md §6.2):transit → QUICKJS;
        // 其余(含未知族)→ NATIVE —— 未知协议永不进 QuickJS 路径,协商必然 Disabled
        val family = protocol.substringBefore('/')
        val engine = if (family == "allbus.transit") EngineKind.QUICKJS else EngineKind.NATIVE

        val caps = raw.arr("capabilities").orEmpty()
            .mapNotNull { it.strOf() }
            .mapNotNull { Capability.fromWire(it) }
            .toSet()
        if (engine == EngineKind.QUICKJS && caps.isEmpty()) {
            throw IllegalArgumentException("capabilities 为空或全部未知")
        }
        // NATIVE 族 capabilities 由工厂按声明派生(gtfs 合同禁止作者声明,由工厂 validate 拒绝)

        val pollHints = raw.obj("pollHintSeconds")?.entries.orEmpty()
            .mapNotNull { (wire, v) ->
                Capability.fromWire(wire)?.let { cap ->
                    v.intOf()?.takeIf { it > 0 }?.let { seconds -> cap to seconds }
                }
            }
            .toMap()

        val net = raw.arr("net").orEmpty().mapNotNull { it.strOf() }

        val settings = raw.arr("settings").orEmpty().mapNotNull { el ->
            val s = el as? JsonObject ?: return@mapNotNull null
            val kind = when (s.str("kind")) {
                "TEXT" -> SettingKind.TEXT
                "SECRET" -> SettingKind.SECRET
                "PASSWORD" -> SettingKind.PASSWORD
                "ENDPOINT" -> SettingKind.ENDPOINT
                "TOGGLE" -> SettingKind.TOGGLE
                else -> return@mapNotNull null
            }
            val key = s.str("key") ?: return@mapNotNull null
            SettingSpec(
                key = key,
                title = s.str("title") ?: key,
                kind = kind,
                required = s.bool("required") ?: false,
                default = s.str("default"),
            )
        }

        // entry 按 engine:QUICKJS 必填(缺省 main.js);NATIVE 可空 = 纯声明式,出现时必须 .js(钩子脚本)
        val entry: String? = when (engine) {
            EngineKind.QUICKJS -> {
                val e = raw.str("entry") ?: "main.js"
                requireEntryRelativeJs(e)
                e
            }
            EngineKind.NATIVE -> raw.str("entry")?.also { requireEntryRelativeJs(it) }
        }

        // 聚合型后端的城市参数(docs/multi-backend.md §6.2):必须指向本 manifest 的 settings 键,
        // 否则宿主无从注入——作者打错键名会静默失效,故在解析期拒绝。
        val cityParam = raw.obj("city")?.str("param")?.takeIf { it.isNotBlank() }
        if (cityParam != null && settings.none { it.key == cityParam }) {
            throw IllegalArgumentException("city.param 必须指向本 manifest 的 settings 键: $cityParam")
        }

        BackendManifest(
            id = BackendId(id),
            name = name,
            version = version,
            protocol = protocol,
            engine = engine,
            capabilities = caps,
            pollHintSeconds = pollHints,
            netAllowlist = net,
            settings = settings,
            scope = parseScope(raw.obj("scope")),
            minHostApi = raw.int("minHostApi") ?: 1,
            entry = entry,
            declaration = if (engine == EngineKind.NATIVE) raw else null,
            cityParam = cityParam,
        )
    }.fold(
        onSuccess = { TransitOutcome.Ok(it) },
        onFailure = { TransitOutcome.Err(TransitError.Parse("manifest 无效: ${it.message}")) },
    )

    private fun requireEntryRelativeJs(entry: String) {
        if (entry.startsWith("/") || entry.split('/').any { it == ".." } || !entry.endsWith(".js")) {
            throw IllegalArgumentException("entry 必须是包内相对 .js 路径: $entry")
        }
    }

    /**
     * `scope` 块(docs/multi-backend.md §6.3):`bounds` 接受数组 `[minLon,minLat,maxLon,maxLat]`
     * (GeoJSON 顺序)或同名对象两种写法;范围/顺序校验交 [GeoBounds] 的 init。
     * `bounds` 畸形 → Parse(覆盖是路由输入,静默丢弃会让自动选城悄悄失效)。
     */
    private fun parseScope(raw: JsonObject?): Scope {
        if (raw == null) return Scope()
        return Scope(
            city = raw.str("city")?.takeIf { it.isNotBlank() },
            region = raw.str("region")?.takeIf { it.isNotBlank() },
            bounds = raw["bounds"]?.let { parseBounds(it) },
        )
    }

    private fun parseBounds(el: JsonElement): GeoBounds {
        val obj = el as? JsonObject
        if (obj != null) {
            val nums = listOf("minLon", "minLat", "maxLon", "maxLat").map { key ->
                obj[key]?.let { (it as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() }
                    ?: throw IllegalArgumentException("scope.bounds.$key 缺失或非数字")
            }
            return GeoBounds(nums[0], nums[1], nums[2], nums[3])
        }
        val arr = el as? JsonArray ?: throw IllegalArgumentException("scope.bounds 必须是数组或对象")
        if (arr.size != 4) throw IllegalArgumentException("scope.bounds 数组必须是 [minLon,minLat,maxLon,maxLat] 四元")
        val nums = arr.map { element ->
            (element as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                ?: throw IllegalArgumentException("scope.bounds 数组必须全部是数字")
        }
        return GeoBounds(nums[0], nums[1], nums[2], nums[3])
    }
}

private fun JsonElement.strOf(): String? = (this as? JsonPrimitive)?.contentOrNull
private fun JsonElement.intOf(): Int? = (this as? JsonPrimitive)?.intOrNull

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
