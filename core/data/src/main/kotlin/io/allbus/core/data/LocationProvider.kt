package io.allbus.core.data

import android.content.Context
import android.location.LocationManager
import io.allbus.core.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 定位接缝:平台实现取最后已知位置;测试注入 Fake。无 GMS 依赖(docs/architecture.md §12 附近站点)。 */
interface LocationProvider {
    suspend fun lastKnownLocation(): GeoPoint?
}

/** 平台 LocationManager:NETWORK(粗略权限即可)优先,GPS 回退;拒绝授权/无定位返回 null。 */
class AndroidLocationProvider(private val context: Context) : LocationProvider {

    override suspend fun lastKnownLocation(): GeoPoint? = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return@withContext null
        listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstNotNullOfOrNull { provider ->
            try {
                manager.getLastKnownLocation(provider)?.let { GeoPoint(it.latitude, it.longitude) }
            } catch (_: SecurityException) {
                null // 未授权
            } catch (_: IllegalArgumentException) {
                null // provider 不可用(如 GPS 关闭)
            }
        }
    }
}
