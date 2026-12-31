package jp.spotnavi.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** 設定画面 */
class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var box: LinearLayout
    private val dp by lazy { resources.displayMetrics.density }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = Prefs(this)
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20), px(8), px(20), px(32)) }
        setContentView(ScrollView(this).apply { addView(box); padForSystemBars(this) })

        button("← 戻る") { finish() }
        heading("案内のしかた")
        slider("探す範囲", 1..20, prefs.radiusKm, { "$it km 以内" }) { prefs.radiusKm = it }
        note("とても有名な場所は、この1.6倍の距離から案内します。")
        slider("解説の間隔", 0..15, prefs.intervalMin, { if (it == 0) "続けて案内" else "$it 分あける" }) { prefs.intervalMin = it }
        toggle("進む方向にあるスポットだけ", prefs.aheadOnly) { prefs.aheadOnly = it }
        slider("案内する場所", 1..3, prefs.minFame, { listOf("すべて", "有名なところ", "とても有名なところだけ")[it - 1] }) { prefs.minFame = it }

        heading("声")
        slider("読む速さ", 6..20, prefs.ratePercent / 10, { "${it / 10}.${it % 10} 倍" }) { prefs.ratePercent = it * 10 }
        slider("解説の音量", 0..10, prefs.volumePercent / 10, { "${it * 10} %" }) { prefs.volumePercent = it * 10 }

        heading("案内する種類")
        Kind.entries.forEach { k -> toggle(k.label, prefs.isKindOn(k)) { prefs.setKind(k, it) } }

        heading("記録")
        button("案内済みの記録を消す（${prefs.narrated().size}か所）") { confirmClear() }
        note("一度案内した場所は、記録を消すまで繰り返しません。")

        heading("バージョン情報")
        add(label("バージョン ${Version.NUMBER}（${Version.DATE}）", 17f, R.color.ink), top = 10)
        note("改善点：${Version.CHANGE}")
        button("家族や友人に教える") { share() }
        button("最新版を確認する") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Version.PAGE))) }

        heading("データの出典")
        note("解説：日本語版Wikipediaの記事から抜粋（CC BY-SA 4.0）。地図でスポットを押すと、元の記事を開けます。\n地図：国土地理院 地理院タイル（淡色地図）\n\n現在地はスマホの中だけで使い、外部に送りません。地図画像を取りに行くときは、表示する範囲だけが国土地理院に伝わります。")
    }

    /** 案内中なら、変えた設定をすぐ反映する */
    override fun onStop() {
        if (AppState.ui.running) startService(DriveService.intent(this, DriveService.ACTION_RELOAD))
        super.onStop()
    }

    /** LINEやメールなどで、配布ページのリンクを送る */
    private fun share() {
        val text = "ドライブ中に観光スポットを声で教えてくれるアプリ「${getString(R.string.app_name)}」（Android用、北海道版）\n${Version.PAGE}"
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "送り方を選ぶ"))
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("案内済みの記録を消しますか？")
            .setMessage("${prefs.narrated().size}か所の記録を消します。元に戻せません。")
            .setPositiveButton("消す") { _, _ -> prefs.clearNarrated(); recreate() }
            .setNegativeButton("やめる", null)
            .show()
    }

    private fun px(v: Int) = (v * dp).toInt()

    private fun add(v: View, top: Int = 0, height: Int = WRAP_CONTENT) =
        box.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, height).apply { topMargin = px(top) })

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(getColor(color)); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun heading(text: String) = add(label(text, 20f, R.color.ink, true), top = 28)
    private fun note(text: String) = add(label(text, 14f, R.color.ink_sub).apply { setLineSpacing(0f, 1.25f) }, top = 6)

    private fun button(text: String, action: () -> Unit) = add(
        Button(this, null, 0, R.style.Btn).apply { this.text = text; setOnClickListener { action() } }, top = 10, height = px(56)
    )

    private fun toggle(text: String, value: Boolean, save: (Boolean) -> Unit) = add(
        Switch(this).apply {
            this.text = text; textSize = 17f; setTextColor(getColor(R.color.ink)); isChecked = value
            minHeight = px(56); setOnCheckedChangeListener { _, on -> save(on) }
        }
    )

    private fun slider(title: String, range: IntRange, value: Int, format: (Int) -> String, save: (Int) -> Unit) {
        val t = label("$title：${format(value)}", 17f, R.color.ink)
        add(t, top = 16)
        add(SeekBar(this).apply {
            min = range.first; max = range.last; progress = value; contentDescription = title
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) { t.text = "$title：${format(v)}"; if (fromUser) save(v) }
                override fun onStartTrackingTouch(s: SeekBar) = Unit
                override fun onStopTrackingTouch(s: SeekBar) = Unit
            })
        }, height = px(48))
    }
}
