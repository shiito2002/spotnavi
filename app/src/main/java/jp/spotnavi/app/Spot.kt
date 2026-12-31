package jp.spotnavi.app

import android.content.Context
import org.json.JSONArray

/** スポットの種類 */
enum class Kind(val key: String, val label: String, val color: Int) {
    SIGHT("sight", "観光名所", 0xFFE0A030.toInt()),
    NATURE("nature", "自然", 0xFF4CA66A.toInt()),
    MOUNTAIN("mountain", "山・峠", 0xFF8A7B5C.toInt()),
    WATER("water", "湖・滝", 0xFF3D8FD1.toInt()),
    COAST("coast", "岬・島・灯台", 0xFF2FA7A7.toInt()),
    ONSEN("onsen", "温泉", 0xFFD9694F.toInt()),
    HISTORY("history", "歴史・建物", 0xFFA66BBE.toInt()),
    SHRINE("shrine", "神社・寺", 0xFFC64B5B.toInt()),
    MUSEUM("museum", "博物館・美術館", 0xFF6C7BD9.toInt()),
    PARK("park", "公園・牧場", 0xFF7DAA3C.toInt()),
    LEISURE("leisure", "遊ぶところ", 0xFFE07FA8.toInt()),
    MICHINOEKI("michinoeki", "道の駅", 0xFF5E9C8C.toInt()),
    STRUCTURE("structure", "橋・ダム", 0xFF7F8C99.toInt());

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: SIGHT
    }
}

/**
 * 観光スポット1件
 * @param fame 知名度。3=とても有名、2=有名、1=その他
 */
data class Spot(
    val id: Int,
    val name: String,
    val yomi: String,
    val lat: Double,
    val lon: Double,
    val kind: Kind,
    val fame: Int,
    val text: String,
    val title: String,
)

/** アプリに同梱したスポットの一覧。最初に1回だけ読み込む */
object SpotStore {
    @Volatile
    var spots: List<Spot> = emptyList()
        private set

    @Synchronized
    fun load(context: Context): List<Spot> {
        if (spots.isNotEmpty()) return spots
        val json = context.assets.open("spots.json").use { it.readBytes().toString(Charsets.UTF_8) }
        val a = JSONArray(json)
        spots = List(a.length()) { i ->
            val o = a.getJSONObject(i)
            Spot(
                id = o.getInt("id"), name = o.getString("name"), yomi = o.optString("yomi"),
                lat = o.getDouble("lat"), lon = o.getDouble("lon"), kind = Kind.of(o.getString("kind")),
                fame = o.getInt("fame"), text = o.getString("text"), title = o.getString("title"),
            )
        }
        return spots
    }
}
