package jp.spotnavi.app

import android.content.Context

/** 設定と、案内済みの記録 */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val done = context.getSharedPreferences("narrated", Context.MODE_PRIVATE)

    var radiusKm: Int
        get() = p.getInt("radius", 5)
        set(v) = p.edit().putInt("radius", v).apply()
    var intervalMin: Int
        get() = p.getInt("interval", 2)
        set(v) = p.edit().putInt("interval", v).apply()
    /** 読み上げの速さ(%) */
    var ratePercent: Int
        get() = p.getInt("rate", 100)
        set(v) = p.edit().putInt("rate", v).apply()
    /** 解説の音量(%) */
    var volumePercent: Int
        get() = p.getInt("volume", 100)
        set(v) = p.edit().putInt("volume", v).apply()
    var minFame: Int
        get() = p.getInt("minFame", 1)
        set(v) = p.edit().putInt("minFame", v).apply()
    var aheadOnly: Boolean
        get() = p.getBoolean("ahead", true)
        set(v) = p.edit().putBoolean("ahead", v).apply()

    fun isKindOn(k: Kind) = p.getBoolean("kind_${k.key}", true)
    fun setKind(k: Kind, on: Boolean) = p.edit().putBoolean("kind_${k.key}", on).apply()

    fun rule() = PickRule(radiusKm.toDouble(), aheadOnly, minFame, Kind.entries.filter { isKindOn(it) }.toSet())

    fun narrated(): Set<Int> = done.all.keys.mapNotNull { it.toIntOrNull() }.toSet()
    fun markNarrated(id: Int) = done.edit().putLong(id.toString(), System.currentTimeMillis()).apply()
    fun clearNarrated() = done.edit().clear().apply()
}
