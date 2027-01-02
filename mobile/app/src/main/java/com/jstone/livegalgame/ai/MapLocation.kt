package com.jstone.livegalgame.ai

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.util.Log
import java.util.Locale
import kotlin.concurrent.thread

/**
 * 左上角小地图/位置区的数据源：系统定位（GPS+网络）+ Geocoder 反查地名。
 * 只在本机显示，不上传；没权限/没定位时只显示等待状态。
 */
object MapLocation : LocationListener {
    @Volatile private var started = false
    private var manager: LocationManager? = null
    @Volatile private var lastGeocodeMs = 0L

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        if (started) return
        val lm = context.getSystemService(Context.LOCATION_SERVICE)
            as? LocationManager ?: return
        manager = lm
        started = true
        val appContext = context.applicationContext
        runCatching {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .forEach { provider ->
                    if (lm.isProviderEnabled(provider)) {
                        lm.getLastKnownLocation(provider)?.let {
                            onLocation(appContext, it)
                        }
                        lm.requestLocationUpdates(provider, 5000L, 5f, this)
                    }
                }
        }.onFailure {
            Log.e("MapLocation", "start failed (permission?)", it)
            started = false
        }
    }

    fun stop() {
        runCatching { manager?.removeUpdates(this) }
        manager = null
        started = false
    }

    override fun onLocationChanged(location: Location) {
        // LocationListener 没有 context，Geocoder 用 GalState 里存的 app context
        GalState.appContext?.let { onLocation(it, location) }
    }

    @Deprecated("deprecated in API 29")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun onLocation(context: Context, location: Location) {
        GalState.locationLat.value = location.latitude
        GalState.locationLon.value = location.longitude
        GalState.locationAccuracyM.value =
            if (location.hasAccuracy()) location.accuracy else -1f
        GalState.locationAltitudeM.value =
            if (location.hasAltitude()) location.altitude else null
        val now = System.currentTimeMillis()
        if (now - lastGeocodeMs < 30000) return
        lastGeocodeMs = now
        thread {
            val name = runCatching {
                @Suppress("DEPRECATION")
                Geocoder(context, Locale.CHINA)
                    .getFromLocation(location.latitude, location.longitude, 1)
                    ?.firstOrNull()?.let { address ->
                        listOfNotNull(
                            address.locality, address.subLocality,
                            address.thoroughfare, address.featureName
                        ).distinct().joinToString("")
                    }
            }.getOrNull()
            // 离线/反查失败就只显示坐标，地名留空
            if (!name.isNullOrBlank()) GalState.locationName.value = name
        }
    }
}
