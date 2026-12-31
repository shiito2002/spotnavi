package jp.spotnavi.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** アプリに入れるデータの点検 */
class DataTest {
    private val json = File("src/main/assets/spots.json").readText()
    private fun values(key: String) = Regex("\"$key\":\"([^\"]*)\"").findAll(json).map { it.groupValues[1] }.toList()
    private fun numbers(key: String) = Regex("\"$key\":([-0-9.]+)").findAll(json).map { it.groupValues[1].toDouble() }.toList()

    @Test fun 件数がそろっている() {
        assertTrue(values("name").size > 1400)
        assertEquals(values("name").size, numbers("lat").size)
        assertEquals(numbers("id").size, numbers("id").toSet().size)
    }

    @Test fun 位置が北海道の中にある() {
        assertTrue(numbers("lat").all { it in 41.33..45.6 })
        assertTrue(numbers("lon").all { it in 139.2..146.0 })
    }

    @Test fun 種類がアプリの分類と合っている() = assertEquals(emptySet<String>(), values("kind").toSet() - Kind.entries.map { it.key }.toSet())

    @Test fun 主な観光地が入っている() {
        val names = values("name")
        listOf("摩周湖", "神の子池", "宗谷岬", "博物館網走監獄", "旭川市旭山動物園", "五稜郭", "ウポポイ", "幸福駅", "天売島").forEach { assertTrue(it, it in names) }
    }

    @Test fun 読み上げに向かない記号が残っていない() =
        assertEquals(emptyList<String>(), values("text").filter { Regex("[\\[\\]{}|=<>*#（）()▲◎]|https?:").containsMatchIn(it) }.map { it.take(20) })

    @Test fun 位置を直したスポットが正しい場所にある() {
        fun lat(name: String) = Regex("\"name\":\"$name\".*?\"lat\":([-0-9.]+)").find(json)!!.groupValues[1].toDouble()
        assertEquals(42.885, lat("喜茂別岳"), 0.01)
        assertEquals(42.913, lat("中岳"), 0.01)
        assertTrue("知床" !in values("name"))
    }

    @Test fun お試し走行は30秒以内に最初の解説が始まる() {
        val spots = Regex("\\{[^{}]*\\}").findAll(json).map { m ->
            fun text(key: String) = Regex("\"$key\":\"([^\"]*)\"").find(m.value)?.groupValues?.get(1) ?: ""
            fun num(key: String) = Regex("\"$key\":([-0-9.]+)").find(m.value)!!.groupValues[1].toDouble()
            Spot(num("id").toInt(), text("name"), text("yomi"), num("lat"), num("lon"), Kind.entries.first { it.key == text("kind") }, num("fame").toInt(), text("text"), text("title"))
        }.toList()
        val (a, b) = DemoSource.route[0] to DemoSource.route[1]
        val t = DemoSource.KMH / 3600 * 30 / Geo.distanceKm(a.first, a.second, b.first, b.second)
        val found = SpotPicker.candidates(
            spots, a.first + (b.first - a.first) * t, a.second + (b.second - a.second) * t,
            Geo.bearing(a.first, a.second, b.first, b.second), emptySet(), PickRule(),
        )
        assertTrue("30秒走っても候補がない", found.isNotEmpty())
    }

    @Test fun 画面に出すバージョンがアプリの版と同じ() {
        val gradle = File("build.gradle.kts").readText()
        assertTrue("versionCode = ${Version.NUMBER}\n" in gradle)
        assertTrue("versionName = \"${Version.NUMBER}\"" in gradle)
    }
}
