package jp.spotnavi.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/** 日本語で読み上げる。ほかの音との譲り合い（音楽を小さくする、ナビの声を待つ）も受け持つ */
class Narrator(
    context: Context,
    private val onReady: (Boolean) -> Unit,
    private val onChange: () -> Unit,
    onEnd: (Nearby, EndReason) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private var ready = false
    private var waitingForOthers = false
    var volume = 1f
    var rate = 1f

    private val engine: SpeechEngine = object : SpeechEngine {
        override fun speak(text: String, id: String) {
            val p = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
            tts.setSpeechRate(rate)
            if (tts.speak(text, TextToSpeech.QUEUE_ADD, p, id) != TextToSpeech.SUCCESS) {
                Log.w(TAG, "読み上げを受け付けてもらえませんでした")
                main.post { playback.onLineOver(id) }
            }
        }

        override fun stop() {
            tts.stop()
        }
    }

    private val playback: Playback<Nearby> = Playback(engine) { item, reason ->
        waitingForOthers = false
        audio.abandonAudioFocusRequest(focus)
        onEnd(item, reason)
        onChange()
    }

    private val focus: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ onFocus(it) }, main)
        .build()

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status -> main.post { onInit(status) } }

    val current: Nearby? get() = playback.current
    val paused: Boolean get() = playback.paused

    private fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS && tts.setLanguage(Locale.JAPAN) >= TextToSpeech.LANG_AVAILABLE
        if (ready) {
            tts.setAudioAttributes(attrs)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) { main.post { playback.onStart(id) } }
                override fun onDone(id: String) { main.post { playback.onLineOver(id) } }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String) { main.post { playback.onLineOver(id) } }
                override fun onError(id: String, code: Int) {
                    Log.w(TAG, "読み上げエラー $code")
                    main.post { playback.onLineOver(id) }
                }
            })
        }
        onReady(ready)
    }

    /** 読み上げを始める。電話中などで音を出せないときは false */
    fun play(item: Nearby, opening: String): Boolean {
        playback.end(EndReason.INTERRUPTED) // 前の解説を片付けてから、音を出す権利をもらい直す
        if (!ready || audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        waitingForOthers = false
        playback.play(item, SpeechText.sentences(opening + item.spot.text))
        onChange()
        return true
    }

    fun togglePause() {
        if (playback.paused) {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            playback.resume()
        } else {
            playback.pause()
            audio.abandonAudioFocusRequest(focus)
        }
        waitingForOthers = false
        onChange()
    }

    fun end(reason: EndReason) = playback.end(reason)

    /** ナビの案内や着信が入ったら待ち、終わったら止めた文の頭から続ける */
    private fun onFocus(change: Int) {
        Log.i(TAG, "音の譲り合い: $change")
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                if (playback.current != null && !playback.paused) {
                    waitingForOthers = true
                    playback.pause()
                }
            AudioManager.AUDIOFOCUS_GAIN -> if (waitingForOthers) {
                waitingForOthers = false
                playback.resume()
            }
            AudioManager.AUDIOFOCUS_LOSS -> playback.end(EndReason.INTERRUPTED)
        }
        onChange()
    }

    fun release() {
        playback.end(EndReason.INTERRUPTED)
        tts.shutdown()
    }

    companion object { private const val TAG = "SpotNavi" }
}
