package jp.spotnavi.app

/** 実際に声を出す部品。テストでは偽物に差し替える */
interface SpeechEngine {
    fun speak(text: String, id: String)
    fun stop()
}

enum class EndReason { FINISHED, STOPPED, SKIPPED, INTERRUPTED }

/**
 * 1件の解説を文ごとに読み上げる。
 *
 * 前のソフトは、停止したときに届く「中断」の合図を「読み終わった」と誤解し、
 * 停止後も続きを話していた。ここでは読み上げのたびに世代番号を変え、
 * 古い世代の合図が後から届いても無視する。
 */
class Playback<T>(private val engine: SpeechEngine, private val onEnd: (T, EndReason) -> Unit) {
    var current: T? = null
        private set
    var paused = false
        private set
    private var lines: List<String> = emptyList()
    private var index = 0
    private var generation = 0

    fun play(item: T, sentences: List<String>) {
        if (current != null) end(EndReason.INTERRUPTED)
        current = item
        lines = sentences
        paused = false
        if (sentences.isEmpty()) end(EndReason.FINISHED) else speakFrom(0)
    }

    private fun speakFrom(i: Int) {
        index = i
        val g = ++generation
        for (k in i until lines.size) engine.speak(lines[k], "$g:$k")
    }

    fun pause() {
        if (current == null || paused) return
        paused = true
        generation++
        engine.stop()
    }

    /** 止めた文の頭から再開する */
    fun resume() {
        if (current == null || !paused) return
        paused = false
        speakFrom(index)
    }

    fun end(reason: EndReason) {
        val item = current ?: return
        current = null
        paused = false
        generation++
        engine.stop()
        onEnd(item, reason)
    }

    fun onStart(id: String) {
        lineOf(id)?.let { index = it }
    }

    /** 1文を読み終えた、または読めなかったとき。最後の文なら完了とする */
    fun onLineOver(id: String) {
        val i = lineOf(id) ?: return
        if (i == lines.lastIndex) end(EndReason.FINISHED)
    }

    /** 今の世代の合図なら文の番号を返す。古い合図なら null */
    private fun lineOf(id: String): Int? {
        val (g, i) = id.split(":").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: return null
        return i.takeIf { g == generation && current != null }
    }
}
