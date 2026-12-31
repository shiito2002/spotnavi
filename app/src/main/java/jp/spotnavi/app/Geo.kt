package jp.spotnavi.app

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 距離と方角の計算 */
object Geo {
    private const val EARTH_KM = 6371.0

    /** 2地点間の距離(km) */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return EARTH_KM * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    /** 1点目から見た2点目の方角(北=0、東=90) */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLon = Math.toRadians(lon2 - lon1)
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val y = sin(dLon) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** 進行方向から見た相対的な角度。右がプラス、左がマイナス(-180〜180) */
    fun relativeAngle(heading: Double, target: Double): Double {
        var d = (target - heading) % 360
        if (d > 180) d -= 360
        if (d <= -180) d += 360
        return d
    }

    fun isAhead(heading: Double, target: Double, range: Double) = abs(relativeAngle(heading, target)) <= range
}
