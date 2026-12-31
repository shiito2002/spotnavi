package jp.spotnavi.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.net.http.HttpResponseCache
import android.util.AttributeSet
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

/** 国土地理院の地図を並べて表示し、現在地とスポットを重ねる */
class TileMapView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var spots: List<Spot> = emptyList()
        set(v) { field = v; invalidate() }
    var narrated: Set<Int> = emptySet()
        set(v) { field = v; invalidate() }
    var activeId: Int? = null
        set(v) { field = v; invalidate() }
    var onSpotTap: ((Spot) -> Unit)? = null
    /** 手で動かしたら現在地を追うのをやめる */
    var following = true
        set(v) { field = v; if (v) here?.let { cx = tileX(it.lon); cy = tileY(it.lat) }; onFollowChange?.invoke(v); invalidate() }
    var onFollowChange: ((Boolean) -> Unit)? = null

    private var here: Here? = null
    private var zoom = 6.6 // 最初は北海道全体を見せる
    // 地図の中心。世界全体を0〜1で表した位置
    private var cx = tileX(142.9)
    private var cy = tileY(43.5)

    private val dp = resources.displayMetrics.density
    private val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val tiles = LruCache<String, Bitmap>(160)
    private val loading = mutableSetOf<String>()
    private val failedAt = HashMap<String, Long>()
    private val pool = Executors.newFixedThreadPool(4)
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        // 夜は明暗だけを反転する。色あいは保つので、水面は青いまま暗くなる
        if (night) colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            0.459f, -1.144f, -0.115f, 0f, 226f,
            -0.341f, -0.344f, -0.115f, 0f, 228f,
            -0.341f, -1.144f, 0.685f, 0f, 232f,
            0f, 0f, 0f, 1f, 0f)))
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 1.5f * dp }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12 * dp; color = if (night) 0xFFE8EDF2.toInt() else 0xFF1D2B36.toInt(); isFakeBoldText = true }
    private val halo = Paint(label).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp; color = if (night) 0xFF17212A.toInt() else Color.WHITE }

    init {
        if (HttpResponseCache.getInstalled() == null) {
            runCatching { HttpResponseCache.install(File(context.cacheDir, "tiles"), 100L * 1024 * 1024) }
        }
    }

    fun setHere(h: Here?) {
        if (h != null && here == null) zoom = 12.0 // 現在地が分かったら周りに寄る
        here = h
        if (h != null && following) { cx = tileX(h.lon); cy = tileY(h.lat) }
        invalidate()
    }

    fun zoomBy(d: Double) {
        zoom = (zoom + d).coerceIn(6.0, 17.0)
        invalidate()
    }

    private fun tileX(lon: Double) = (lon + 180) / 360
    private fun tileY(lat: Double) = (1 - ln(tan(Math.toRadians(lat)) + 1 / kotlin.math.cos(Math.toRadians(lat))) / PI) / 2
    private fun worldPx() = 256 * dp * 2.0.pow(zoom)
    private fun sx(lon: Double) = ((tileX(lon) - cx) * worldPx() + width / 2).toFloat()
    private fun sy(lat: Double) = ((tileY(lat) - cy) * worldPx() + height / 2).toFloat()

    override fun onDraw(c: Canvas) {
        c.drawColor(if (night) 0xFF1B252E.toInt() else 0xFFE9EDEE.toInt())
        val z = floor(zoom + 0.3).toInt().coerceIn(5, 18)
        val n = 1 shl z
        val size = worldPx() / n
        val left = cx * n - width / 2 / size
        val top = cy * n - height / 2 / size
        for (x in floor(left).toInt()..floor(left + width / size).toInt()) {
            for (y in floor(top).toInt()..floor(top + height / size).toInt()) {
                if (x !in 0 until n || y !in 0 until n) continue
                val px = ((x - left) * size).toFloat()
                val py = ((y - top) * size).toFloat()
                tile(z, x, y)?.let { c.drawBitmap(it, null, android.graphics.RectF(px, py, px + size.toFloat() + 0.5f, py + size.toFloat() + 0.5f), tilePaint) }
            }
        }
        drawSpots(c)
        here?.let { drawHere(c, it) }
    }

    /** 見えている範囲のスポット。広い範囲を見ているときは有名な場所だけにする */
    private fun visible(): List<Spot> {
        val minFame = if (zoom < 9) 3 else if (zoom < 11) 2 else 1
        return spots.filter { s ->
            (s.fame >= minFame || s.id == activeId) && sx(s.lon) in -20f..width + 20f && sy(s.lat) in -20f..height + 20f
        }.sortedBy { it.fame }
    }

    private fun drawSpots(c: Canvas) {
        val used = mutableListOf<android.graphics.RectF>()
        val list = visible()
        for (s in list) {
            val x = sx(s.lon); val y = sy(s.lat)
            val r = (if (s.id == activeId) 9f else 4f + s.fame) * dp
            dot.color = s.kind.color
            dot.alpha = if (s.id in narrated && s.id != activeId) 90 else 255
            c.drawCircle(x, y, r, dot)
            c.drawCircle(x, y, r, ring)
        }
        // 名前は有名な順に、重ならないものだけ書く
        for (s in list.asReversed()) {
            val x = sx(s.lon) + 11 * dp; val y = sy(s.lat) + 4 * dp
            val box = android.graphics.RectF(x, y - 12 * dp, x + label.measureText(s.name), y + 4 * dp)
            if (used.size >= 25 || used.any { android.graphics.RectF.intersects(it, box) }) continue
            used += box
            c.drawText(s.name, x, y, halo)
            c.drawText(s.name, x, y, label)
        }
    }

    private fun drawHere(c: Canvas, h: Here) {
        val x = sx(h.lon); val y = sy(h.lat)
        dot.color = 0xFF1769E0.toInt()
        val heading = h.heading
        if (heading == null) {
            c.drawCircle(x, y, 9 * dp, dot)
            c.drawCircle(x, y, 9 * dp, ring)
            return
        }
        val arrow = Path().apply {
            moveTo(0f, -15 * dp); lineTo(10 * dp, 11 * dp); lineTo(0f, 5 * dp); lineTo(-10 * dp, 11 * dp); close()
        }
        c.save()
        c.translate(x, y)
        c.rotate(heading.toFloat())
        c.drawPath(arrow, dot)
        c.drawPath(arrow, ring)
        c.restore()
    }

    private fun tile(z: Int, x: Int, y: Int): Bitmap? {
        val key = "$z/$x/$y"
        tiles.get(key)?.let { return it }
        // 圏外のときに何度も取りに行かないよう、失敗したら30秒あける
        if (key in loading || System.currentTimeMillis() - (failedAt[key] ?: 0) < 30_000) return null
        loading += key
        pool.execute {
            val bmp = runCatching {
                val con = URL("https://cyberjapandata.gsi.go.jp/xyz/pale/$key.png").openConnection() as HttpURLConnection
                con.connectTimeout = 8000
                con.readTimeout = 8000
                con.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            post {
                loading -= key
                if (bmp != null) { tiles.put(key, bmp); failedAt -= key; invalidate() } else failedAt[key] = System.currentTimeMillis()
            }
        }
        return null
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (following) following = false
            cx += dx / worldPx()
            cy = (cy + dy / worldPx()).coerceIn(0.0, 1.0)
            invalidate()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val hit = visible().map { it to hypot(sx(it.lon) - e.x, sy(it.lat) - e.y) }.filter { it.second < 28 * dp }.minByOrNull { it.second }
            hit?.let { performClick(); onSpotTap?.invoke(it.first) }
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean { zoomBy(1.0); return true }
    })

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomBy(ln(d.scaleFactor.toDouble()) / ln(2.0)); return true }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pinch.onTouchEvent(e)
        if (!pinch.isInProgress) gestures.onTouchEvent(e)
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        HttpResponseCache.getInstalled()?.flush()
        pool.shutdownNow()
    }
}
