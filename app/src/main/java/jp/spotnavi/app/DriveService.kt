package jp.spotnavi.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlin.concurrent.thread

/**
 * 案内の本体。通知を出したまま動く「フォアグラウンドサービス」なので、
 * ほかのアプリを使っている間や画面を消している間も止まらない。
 */
class DriveService : Service() {
    private lateinit var prefs: Prefs
    private lateinit var narrator: Narrator
    private var wakeLock: PowerManager.WakeLock? = null
    private var source: PositionSource? = null
    private var spots: List<Spot> = emptyList()
    private var narrated: Set<Int> = emptySet()

    /** お試し走行中か。お試しで流れた解説は記録に残さず、本番の案内に影響させない */
    private var demo = false
    private var here: Here? = null
    private var quietUntil = 0L // この時刻までは次の解説を始めない
    private var ticks = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        narrator = Narrator(
            this,
            onReady = { ok ->
                if (ok) { quietUntil = 0; tick() } // 準備ができたら、待たずに最初の解説を始める
                else say("日本語の読み上げ機能が使えません。スマホの設定で音声データを入れてください")
            },
            onChange = { refresh() },
            onEnd = ::onNarrationEnd,
        )
        thread {
            val loaded = SpotStore.load(this)
            mainExecutor.execute { spots = loaded; tick() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> begin(intent.getBooleanExtra(EXTRA_DEMO, false))
            ACTION_QUIT -> stopSelf()
            ACTION_PAUSE -> narrator.togglePause()
            ACTION_STOP -> narrator.end(EndReason.STOPPED)
            ACTION_NEXT -> next()
            ACTION_SPOT -> playSpot(intent.getIntExtra(EXTRA_ID, 0))
            ACTION_RELOAD -> { if (!demo) narrated = prefs.narrated(); applySound(); tick() }
        }
        // 強制終了されたときに勝手に再開しない（位置情報は画面を開いたときだけ始められるため）
        return START_NOT_STICKY
    }

    private fun begin(demo: Boolean) {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "案内中の表示", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(NOTE_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        if (wakeLock == null) {
            // 画面を消していても、次のスポットを探し続けられるようにする
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "spotnavi:drive").apply { acquire(12 * 60 * 60 * 1000L) }
        }
        this.demo = demo
        narrated = if (demo) emptySet() else prefs.narrated()
        applySound()
        source?.stop()
        here = null
        quietUntil = 0
        source = (if (demo) DemoSource() else GpsSource(this)).also { s ->
            s.start { h -> here = h; tick() }
        }
        AppState.update { UiState(running = true, demo = demo, message = if (demo) "お試し走行を始めました" else "現在地を確認しています") }
        Log.i(TAG, "開始 demo=$demo")
    }

    private fun applySound() {
        narrator.rate = prefs.ratePercent / 100f
        narrator.volume = prefs.volumePercent / 100f
    }

    /** 位置が変わるたびに呼ばれる。読み上げ中でなければ次のスポットを探す */
    private fun tick() {
        val h = here ?: return
        ticks++
        // 居場所を記録に残さないよう、回数だけを書く
        if (ticks % 15 == 0) Log.i(TAG, "位置更新 $ticks 回目 読み上げ中=${narrator.current != null}")
        if (narrator.current == null && SystemClock.elapsedRealtime() >= quietUntil) startNext(h)
        refresh()
    }

    private fun candidates(h: Here) = SpotPicker.candidates(spots, h.lat, h.lon, h.heading, narrated, prefs.rule())

    private fun startNext(h: Here): Boolean {
        val n = candidates(h).firstOrNull() ?: return false
        return play(n, h)
    }

    private fun play(n: Nearby, h: Here?): Boolean {
        val ok = narrator.play(n, SpeechText.opening(n, h?.heading))
        Log.i(TAG, "解説 ${n.spot.name} 開始=$ok")
        // 電話中などで話せないときは、少し待ってからやり直す
        if (!ok) quietUntil = SystemClock.elapsedRealtime() + 10_000
        return ok
    }

    /** 今の解説を飛ばして、すぐ次へ進む */
    private fun next() {
        narrator.end(EndReason.SKIPPED)
        quietUntil = 0
        val h = here ?: return
        if (!startNext(h)) say("近くに次のスポットはまだありません")
    }

    /** 地図で選んだスポットの解説を始める */
    private fun playSpot(id: Int) {
        val s = spots.firstOrNull { it.id == id } ?: return
        val h = here ?: return
        narrator.end(EndReason.SKIPPED)
        play(Nearby(s, Geo.distanceKm(h.lat, h.lon, s.lat, s.lon), Geo.bearing(h.lat, h.lon, s.lat, s.lon)), h)
    }

    private fun onNarrationEnd(n: Nearby, reason: EndReason) {
        Log.i(TAG, "解説 ${n.spot.name} 終了=$reason")
        // 着信などで中断されたものは記録せず、あとでもう一度案内する
        if (reason != EndReason.INTERRUPTED) {
            if (!demo) prefs.markNarrated(n.spot.id)
            narrated = narrated + n.spot.id
        }
        quietUntil = SystemClock.elapsedRealtime() + maxOf(prefs.intervalMin * 60_000L, 3_000L)
    }

    private fun say(message: String) = AppState.update { it.copy(message = message) }

    private fun refresh() {
        if (!AppState.ui.running) return
        val before = AppState.ui
        val h = here
        val now = narrator.current
        val next = if (h == null) null else candidates(h).firstOrNull { it.spot.id != now?.spot?.id }?.spot?.name
        AppState.update {
            it.copy(
                here = h, current = now, paused = narrator.paused, nextName = next,
                message = if (h != null && it.here == null) "" else if (now != null) "" else it.message,
            )
        }
        val after = AppState.ui
        if (before.current?.spot?.id != after.current?.spot?.id || before.paused != after.paused) {
            getSystemService(NotificationManager::class.java).notify(NOTE_ID, notification())
        }
    }

    private fun notification(): Notification {
        val ui = AppState.ui
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_note)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentTitle(ui.current?.spot?.name ?: "観光スポットを探しています")
            .setContentText(ui.current?.let { if (ui.paused) "一時停止中" else "解説中" } ?: "近づくと声でお知らせします")
        if (ui.current != null) {
            b.addAction(action(ACTION_PAUSE, if (ui.paused) "再開" else "一時停止"))
            b.addAction(action(ACTION_NEXT, "次へ"))
        }
        return b.addAction(action(ACTION_QUIT, "案内を終える")).build()
    }

    private fun action(name: String, label: String): Notification.Action {
        val pi = PendingIntent.getService(this, name.hashCode(), intent(this, name), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_note), label, pi).build()
    }

    override fun onDestroy() {
        Log.i(TAG, "終了")
        source?.stop()
        narrator.release()
        wakeLock?.takeIf { it.isHeld }?.release()
        AppState.update { UiState() }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SpotNavi"
        private const val CHANNEL = "drive"
        private const val NOTE_ID = 1
        const val ACTION_START = "start"
        const val ACTION_QUIT = "quit"
        const val ACTION_PAUSE = "pause"
        const val ACTION_STOP = "stop"
        const val ACTION_NEXT = "next"
        const val ACTION_SPOT = "spot"
        const val ACTION_RELOAD = "reload"
        const val EXTRA_DEMO = "demo"
        const val EXTRA_ID = "id"

        fun intent(c: Context, action: String): Intent = Intent(c, DriveService::class.java).setAction(action)
    }
}
