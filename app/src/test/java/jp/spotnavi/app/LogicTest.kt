package jp.spotnavi.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickerTest {
    private fun spot(id: Int, name: String, lat: Double, lon: Double, fame: Int = 1, kind: Kind = Kind.SIGHT) =
        Spot(id, name, "", lat, lon, kind, fame, "解説。", name)

    // 現在地(43.5, 144.5)。緯度0.01度は約1.1km
    private val north = spot(1, "北2km", 43.518, 144.5)
    private val south = spot(2, "南1km", 43.491, 144.5)
    private val farFamous = spot(3, "北7km有名", 43.563, 144.5, fame = 3)
    private val farPlain = spot(4, "北7km", 43.563, 144.501)
    private val all = listOf(north, south, farFamous, farPlain)

    private fun names(heading: Double?, narrated: Set<Int> = emptySet(), rule: PickRule = PickRule()) =
        SpotPicker.candidates(all, 43.5, 144.5, heading, narrated, rule).map { it.spot.name }

    @Test fun 進む方向のスポットだけを選ぶ() {
        assertFalse("南1km" in names(0.0))
        assertEquals(listOf("南1km"), names(180.0))
    }

    @Test fun 向きが分からないときは全方向を対象にする() = assertTrue("南1km" in names(null))

    @Test fun 有名な場所は範囲の外でも少し先まで拾う() {
        val n = names(0.0)
        assertTrue("北7km有名" in n)
        assertFalse("北7km" in n)
    }

    @Test fun 案内済みは選ばない() = assertFalse("北2km" in names(0.0, narrated = setOf(1)))

    @Test fun 種類と知名度で絞れる() {
        assertEquals(listOf("北7km有名"), names(0.0, rule = PickRule(minFame = 3)))
        assertEquals(emptyList<String>(), names(0.0, rule = PickRule(kinds = setOf(Kind.ONSEN))))
    }

    @Test fun 移動すると新しいスポットが見つかる() {
        // 前のソフトは最初の1回しか探さなかった
        assertFalse("北7km" in names(0.0))
        assertTrue("北7km" in SpotPicker.candidates(all, 43.53, 144.5, 0.0, emptySet(), PickRule()).map { it.spot.name })
    }

    @Test fun 方角と距離の計算() {
        assertEquals(1.11, Geo.distanceKm(43.5, 144.5, 43.51, 144.5), 0.01)
        assertEquals(90.0, Geo.bearing(43.5, 144.5, 43.5, 144.6), 0.1)
        assertEquals(20.0, Geo.relativeAngle(350.0, 10.0), 0.001)
        assertEquals(-20.0, Geo.relativeAngle(10.0, 350.0), 0.001)
    }

    @Test fun 最初の一言() {
        val lake = Spot(9, "摩周湖", "ましゅうこ", 0.0, 0.0, Kind.WATER, 3, "", "摩周湖")
        assertEquals("右手、およそ3キロのところに、ましゅうこ、があります。", SpeechText.opening(Nearby(lake, 3.2, 90.0), 30.0))
        assertEquals("左手、およそ600メートルのところに、ましゅうこ、があります。", SpeechText.opening(Nearby(lake, 0.6, 300.0), 0.0))
        assertEquals("この先、すぐ近くに、ましゅうこ、があります。", SpeechText.opening(Nearby(lake, 0.1, 5.0), 0.0))
        assertEquals("ここからおよそ3キロのところに、ましゅうこ、があります。", SpeechText.opening(Nearby(lake, 3.0, 5.0), null))
    }

    @Test fun 文に分ける() = assertEquals(listOf("一つ目。", "二つ目！", "三つ目"), SpeechText.sentences("一つ目。二つ目！\n三つ目"))
}

class PlaybackTest {
    /** 本物と同じく、止めると「中断」の合図が後から届く偽の読み上げ機能 */
    private class FakeEngine : SpeechEngine {
        val queue = ArrayDeque<Pair<String, String>>()
        val late = mutableListOf<String>()
        val spoken = mutableListOf<String>()
        override fun speak(text: String, id: String) { queue += text to id }
        override fun stop() { late += queue.map { it.second }; queue.clear() }
    }

    private val engine = FakeEngine()
    private val ended = mutableListOf<Pair<String, EndReason>>()
    private val p = Playback<String>(engine) { item, reason -> ended += item to reason }

    private fun readOne() {
        val (text, id) = engine.queue.removeFirst()
        p.onStart(id); engine.spoken += text; p.onLineOver(id)
    }

    private fun deliverLate() { engine.late.toList().forEach { p.onLineOver(it) }; engine.late.clear() }

    @Test fun 最後まで読むと完了になる() {
        p.play("A", listOf("a1", "a2"))
        readOne(); assertTrue(ended.isEmpty())
        readOne(); assertEquals(listOf("A" to EndReason.FINISHED), ended)
    }

    @Test fun 停止したあとに続きを話さない() {
        p.play("A", listOf("a1", "a2", "a3"))
        readOne(); p.end(EndReason.STOPPED); deliverLate()
        assertNull(p.current)
        assertTrue(engine.queue.isEmpty())
        assertEquals(listOf("A" to EndReason.STOPPED), ended)
    }

    @Test fun スキップしたあとに前の解説が割り込まない() {
        p.play("A", listOf("a1", "a2", "a3"))
        readOne(); p.end(EndReason.SKIPPED)
        p.play("B", listOf("b1", "b2"))
        deliverLate()
        assertEquals("B", p.current)
        readOne(); readOne()
        assertEquals(listOf("a1", "b1", "b2"), engine.spoken)
        assertEquals(listOf("A" to EndReason.SKIPPED, "B" to EndReason.FINISHED), ended)
    }

    @Test fun 一時停止すると止めた文の頭から再開する() {
        p.play("A", listOf("a1", "a2", "a3"))
        readOne()
        p.onStart(engine.queue.first().second) // a2を読み始めたところで止める
        p.pause(); deliverLate()
        assertTrue(p.paused); assertEquals("A", p.current); assertTrue(engine.queue.isEmpty())
        p.resume()
        assertEquals(listOf("a2", "a3"), engine.queue.map { it.first })
    }

    @Test fun 読めない文があっても止まらずに終わる() {
        p.play("A", listOf("a1", "a2"))
        p.onLineOver(engine.queue.removeFirst().second) // 1文目は開始の合図なしで失敗
        p.onLineOver(engine.queue.removeFirst().second)
        assertEquals(listOf("A" to EndReason.FINISHED), ended)
    }
}
