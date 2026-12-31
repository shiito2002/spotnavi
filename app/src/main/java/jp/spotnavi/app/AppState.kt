package jp.spotnavi.app

/** 今の位置と動き */
data class Here(val lat: Double, val lon: Double, val heading: Double?, val kmh: Double)

/** 画面に出す今の状態 */
data class UiState(
    val running: Boolean = false,
    val demo: Boolean = false,
    val here: Here? = null,
    val current: Nearby? = null,
    val paused: Boolean = false,
    val nextName: String? = null,
    val message: String = "",
)

/** サービスと画面で共有する状態。必ずメインスレッドから触る */
object AppState {
    var ui = UiState()
        private set
    private val listeners = mutableSetOf<(UiState) -> Unit>()

    fun update(change: (UiState) -> UiState) {
        val next = change(ui)
        if (next == ui) return
        ui = next
        listeners.toList().forEach { it(next) }
    }

    fun listen(l: (UiState) -> Unit) {
        listeners += l
        l(ui)
    }

    fun unlisten(l: (UiState) -> Unit) {
        listeners -= l
    }
}
