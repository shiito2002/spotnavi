package jp.spotnavi.app

import kotlin.math.abs
import kotlin.math.roundToInt

/** スポットを選ぶときの条件 */
data class PickRule(
    val radiusKm: Double = 5.0,
    val aheadOnly: Boolean = true,
    val minFame: Int = 1,
    val kinds: Set<Kind> = Kind.entries.toSet(),
)

/** 近くにあるスポット。距離と方角を添えたもの */
data class Nearby(val spot: Spot, val km: Double, val bearing: Double)

/** 次に案内するスポットを選ぶ。Androidの機能に頼らないので単体でテストできる */
object SpotPicker {
    private const val AHEAD_DEG = 60.0

    /** とても有名な場所は、少し遠くからでも案内する */
    fun reachKm(spot: Spot, rule: PickRule) = rule.radiusKm * if (spot.fame >= 3) 1.6 else 1.0

    /** 条件に合うスポットを、案内したい順に並べて返す */
    fun candidates(
        spots: List<Spot>, lat: Double, lon: Double, heading: Double?,
        narrated: Set<Int>, rule: PickRule,
    ): List<Nearby> {
        // 計算を減らすため、緯度が明らかに離れたものを先に除く
        val latRange = rule.radiusKm * 1.6 / 111.0
        return spots.asSequence()
            .filter { abs(it.lat - lat) <= latRange && it.fame >= rule.minFame && it.kind in rule.kinds && it.id !in narrated }
            .map { Nearby(it, Geo.distanceKm(lat, lon, it.lat, it.lon), Geo.bearing(lat, lon, it.lat, it.lon)) }
            .filter { it.km <= reachKm(it.spot, rule) }
            .filter { !rule.aheadOnly || heading == null || Geo.isAhead(heading, it.bearing, AHEAD_DEG) }
            .sortedByDescending { score(it, rule) }
            .toList()
    }

    /** 有名なほど、また近いほど先に案内する */
    private fun score(n: Nearby, rule: PickRule) = n.spot.fame - 1.5 * n.km / reachKm(n.spot, rule)
}

/** 読み上げる文章を組み立てる */
object SpeechText {
    /** 「右手、およそ3キロ先に、摩周湖があります。」のような最初の一言 */
    fun opening(n: Nearby, heading: Double?): String {
        val name = n.spot.yomi.ifEmpty { n.spot.name }
        val side = heading?.let {
            val a = Geo.relativeAngle(it, n.bearing)
            when {
                abs(a) <= 20 -> "この先"
                abs(a) > 110 -> "後ろの方向"
                a > 0 -> "右手"
                else -> "左手"
            }
        }
        val place = if (n.km < 0.3) "すぐ近くに" else "${distance(n.km)}のところに"
        return "${side ?: "ここから"}${if (side == null) "" else "、"}$place、$name、があります。"
    }

    fun distance(km: Double) =
        if (km < 0.95) "およそ${(km * 10).roundToInt().coerceAtLeast(1) * 100}メートル" else "およそ${km.roundToInt()}キロ"

    /** 文の区切りで分ける。一時停止のあと、止めた文の頭から再開するために使う */
    fun sentences(text: String): List<String> =
        Regex("[^。！？\\n]+[。！？]?").findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.toList()
}
