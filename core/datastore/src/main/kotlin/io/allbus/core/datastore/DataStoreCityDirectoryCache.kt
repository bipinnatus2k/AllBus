package io.allbus.core.datastore

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CachedDirectory
import io.allbus.core.backend.CityDirectoryCache
import io.allbus.core.model.CityInfo
import io.allbus.core.model.GeoPoint
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 城市目录快照的 DataStore 适配器(docs/multi-backend.md §6.1)。
 * 存的是宿主自己的快照 DTO(不是后端 wire 格式)——上游改字段不会让旧快照解不出来。
 * 损坏/不可解析 → 视为无缓存(仓库会重拉),不抛。
 */
class DataStoreCityDirectoryCache(private val settings: SettingsStore) : CityDirectoryCache {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(backendId: BackendId): CachedDirectory? {
        val (raw, at) = settings.cityDirectorySnapshot(backendId.raw) ?: return null
        val snap = runCatching { json.decodeFromString(CityDirectorySnapshot.serializer(), raw) }.getOrNull()
            ?: return null
        return CachedDirectory(snap.cities.map { it.toDomain() }, at)
    }

    override suspend fun store(backendId: BackendId, entry: CachedDirectory) {
        val snap = CityDirectorySnapshot(entry.cities.map { CitySnapshot.of(it) })
        settings.setCityDirectorySnapshot(
            backendId.raw,
            json.encodeToString(CityDirectorySnapshot.serializer(), snap),
            entry.fetchedAtMs,
        )
    }
}

@Serializable
private data class CityDirectorySnapshot(val cities: List<CitySnapshot>)

@Serializable
private data class CitySnapshot(
    val id: String,
    val name: String,
    val region: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
) {
    fun toDomain() = CityInfo(
        id = id,
        name = name,
        region = region,
        center = if (lat != null && lon != null) GeoPoint(lat, lon) else null,
    )

    companion object {
        fun of(city: CityInfo) = CitySnapshot(
            id = city.id,
            name = city.name,
            region = city.region,
            lat = city.center?.lat,
            lon = city.center?.lon,
        )
    }
}
