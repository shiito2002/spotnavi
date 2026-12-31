package jp.spotnavi.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** メイン画面。地図と、今の解説、操作ボタンを出す */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private val map by lazy { findViewById<TileMapView>(R.id.map) }
    private val listener: (UiState) -> Unit = { show(it) }
    private var shownId: Int? = null
    private var wantDemo = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = Prefs(this)
        setContentView(R.layout.main)
        padForSystemBars(findViewById(R.id.root))

        click(R.id.settings) { startActivity(Intent(this, SettingsActivity::class.java)) }
        click(R.id.zoomIn) { map.zoomBy(1.0) }
        click(R.id.zoomOut) { map.zoomBy(-1.0) }
        click(R.id.follow) { map.following = true }
        click(R.id.stop) { send(DriveService.ACTION_STOP) }
        click(R.id.pause) { send(DriveService.ACTION_PAUSE) }
        click(R.id.next) { send(DriveService.ACTION_NEXT) }
        click(R.id.start) { if (AppState.ui.running) send(DriveService.ACTION_QUIT) else begin(false) }
        click(R.id.demo) { begin(true) }
        map.onFollowChange = { findViewById<View>(R.id.follow).visibility = if (it) View.GONE else View.VISIBLE }
        map.onSpotTap = { openSpot(it) }

        thread {
            val s = SpotStore.load(this)
            runOnUiThread { map.spots = s; show(AppState.ui) }
        }
    }

    override fun onStart() {
        super.onStart()
        AppState.listen(listener)
    }

    override fun onStop() {
        AppState.unlisten(listener)
        super.onStop()
    }

    private fun click(id: Int, action: () -> Unit) = findViewById<View>(id).setOnClickListener { action() }

    private fun send(action: String) {
        if (AppState.ui.running) startService(DriveService.intent(this, action))
    }

    // --- 開始と許可 ---

    private fun hasLocation() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun begin(demo: Boolean) {
        wantDemo = demo
        if (hasLocation()) return launchDrive()
        requestPermissions(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS), 1
        )
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (results.isEmpty()) return
        if (hasLocation()) return launchDrive()
        AlertDialog.Builder(this)
            .setTitle("「正確な位置情報」の許可が必要です")
            .setMessage("近くのスポットを見つけるために使います。位置を外部に送ることはありません。設定の「権限」→「位置情報」で「アプリの使用中のみ許可」を選び、「正確な位置情報を使用」をオンにしてください。")
            .setPositiveButton("設定を開く") { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun launchDrive() {
        map.following = true
        startForegroundService(DriveService.intent(this, DriveService.ACTION_START).putExtra(DriveService.EXTRA_DEMO, wantDemo))
    }

    // --- 表示 ---

    private fun show(ui: UiState) {
        val now = ui.current
        text(R.id.status, when {
            !ui.running -> "停止中"
            ui.here == null -> "現在地を確認しています"
            else -> (if (ui.demo) "お試し走行中" else "案内中") + "　${ui.here.kmh.roundToInt()} km/h"
        })
        text(R.id.kind, now?.let { "${it.spot.kind.label}　${SpeechText.distance(it.km).removePrefix("およそ")}" + if (ui.paused) "　一時停止中" else "" }
            ?: if (ui.running) "次の候補" else "北海道 ${SpotStore.spots.size}か所を収録")
        text(R.id.name, now?.spot?.name ?: when {
            !ui.running -> "近づくと声でお知らせします"
            else -> ui.nextName ?: "近くのスポットを探しています"
        })
        text(R.id.text, now?.spot?.text ?: when {
            ui.message.isNotEmpty() -> ui.message
            ui.running -> "ほかのアプリを開いても、画面を消しても案内は続きます。"
            else -> "「案内を始める」を押したあとは、地図アプリに切り替えても大丈夫です。"
        })
        if (now?.spot?.id != shownId) {
            shownId = now?.spot?.id
            findViewById<ScrollView>(R.id.scroll).scrollTo(0, 0)
            map.narrated = prefs.narrated()
        }
        visible(R.id.controls, ui.running)
        enable(R.id.stop, now != null)
        enable(R.id.pause, now != null)
        text(R.id.pause, if (ui.paused) "再開" else "一時停止")
        text(R.id.start, if (ui.running) "案内を終える" else "案内を始める")
        visible(R.id.demo, !ui.running)
        map.activeId = now?.spot?.id
        map.setHere(ui.here)
    }

    private fun text(id: Int, value: String) {
        val v = findViewById<TextView>(id)
        if (v.text.toString() != value) v.text = value
    }

    private fun visible(id: Int, on: Boolean) { findViewById<View>(id).visibility = if (on) View.VISIBLE else View.GONE }

    private fun enable(id: Int, on: Boolean) {
        findViewById<Button>(id).apply { isEnabled = on; alpha = if (on) 1f else 0.4f }
    }

    /** 地図で選んだスポットの説明 */
    private fun openSpot(s: Spot) {
        val b = AlertDialog.Builder(this)
            .setTitle(s.name)
            .setMessage("${s.kind.label}\n\n${s.text}\n\n出典：Wikipedia「${s.title}」（CC BY-SA 4.0、一部を抜粋）")
            .setNegativeButton("閉じる", null)
            .setNeutralButton("Wikipediaで開く") { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ja.wikipedia.org/wiki/" + Uri.encode(s.title))))
            }
        if (AppState.ui.here != null) b.setPositiveButton("聞く") { _, _ ->
            startService(DriveService.intent(this, DriveService.ACTION_SPOT).putExtra(DriveService.EXTRA_ID, s.id))
        }
        b.show()
    }
}

/** 時計や操作バーと重ならないように余白をとる */
fun padForSystemBars(root: View) = root.setOnApplyWindowInsetsListener { v, insets ->
    val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
    v.setPadding(i.left, i.top, i.right, i.bottom)
    insets
}
