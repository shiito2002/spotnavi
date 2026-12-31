package jp.spotnavi.app

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Handler
import android.os.Looper

/** 位置を知らせ続けるもの。本物のGPSと、家で試すための「お試し走行」がある */
interface PositionSource {
    fun start(onMove: (Here) -> Unit)
    fun stop()
}

class GpsSource(context: Context) : PositionSource, LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var onMove: ((Here) -> Unit)? = null
    private var last: Location? = null
    private var heading: Double? = null

    // 権限は画面側で確認してから開始する
    @SuppressLint("MissingPermission")
    override fun start(onMove: (Here) -> Unit) {
        this.onMove = onMove
        val request = LocationRequest.Builder(INTERVAL_MS).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER).first { it in manager.allProviders }
        manager.requestLocationUpdates(provider, request, { Handler(Looper.getMainLooper()).post(it) }, this)
    }

    override fun stop() {
        manager.removeUpdates(this)
        onMove = null
    }

    override fun onLocationChanged(l: Location) {
        val prev = last
        val moved = prev?.distanceTo(l)?.toDouble() ?: 0.0
        val seconds = prev?.let { (l.elapsedRealtimeNanos - it.elapsedRealtimeNanos) / 1e9 } ?: 0.0
        val kmh = when {
            l.hasSpeed() -> l.speed * 3.6
            seconds > 0 -> moved / seconds * 3.6
            else -> 0.0
        }
        // 止まっている間は方角が乱れるので、動いているときだけ更新する
        if (kmh > MOVING_KMH) {
            if (l.hasBearing()) heading = l.bearing.toDouble()
            else if (prev != null && moved > 10) heading = Geo.bearing(prev.latitude, prev.longitude, l.latitude, l.longitude)
        }
        last = l
        onMove?.invoke(Here(l.latitude, l.longitude, heading, kmh))
    }

    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    companion object {
        const val INTERVAL_MS = 2000L
        const val MOVING_KMH = 8.0
    }
}

/** 弟子屈の町から摩周湖、川湯温泉、屈斜路湖、美幌峠へ時速80kmで走ったことにする */
class DemoSource : PositionSource {
    private val handler = Handler(Looper.getMainLooper())
    private var leg = 0
    private var doneKm = 0.0

    override fun start(onMove: (Here) -> Unit) {
        handler.post(object : Runnable {
            override fun run() {
                onMove(step())
                handler.postDelayed(this, STEP_MS)
            }
        })
    }

    override fun stop() = handler.removeCallbacksAndMessages(null)

    private fun step(): Here {
        doneKm += KMH * STEP_MS / 3_600_000.0
        while (true) {
            val (a, b) = route[leg] to route[leg + 1]
            val km = Geo.distanceKm(a.first, a.second, b.first, b.second)
            if (doneKm < km) {
                val t = doneKm / km
                return Here(
                    a.first + (b.first - a.first) * t, a.second + (b.second - a.second) * t,
                    Geo.bearing(a.first, a.second, b.first, b.second), KMH,
                )
            }
            doneKm -= km
            leg = (leg + 1) % (route.size - 1) // 終点まで行ったら出発点に戻る
        }
    }

    companion object {
        const val KMH = 80.0

        /** 走る道のり。始めてすぐ解説が流れるよう、摩周湖の案内が始まる少し手前から出発する */
        val route = listOf(
            43.5180 to 144.4830, 43.5553 to 144.5085, 43.5750 to 144.4930,
            43.6010 to 144.4600, 43.6330 to 144.4430, 43.6400 to 144.4200, 43.6130 to 144.3800,
            43.5700 to 144.3300, 43.6100 to 144.2700, 43.6480 to 144.2480,
        )
        const val STEP_MS = 1000L
    }
}
