package com.monobeam.wear

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

class WearAudio(private val context: Context) : TextToSpeech.OnInitListener {
    companion object {
        private const val GOOGLE_TTS_ENGINE = "com.google.android.tts"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var triedFallback = false
    private var tts: TextToSpeech? = TextToSpeech(context, this, GOOGLE_TTS_ENGINE)
    private var ttsReady = false
    private var pendingJob: Job? = null

    private val soundPool: SoundPool
    private val routeReadyId: Int
    private val turnId: Int
    private val oledId: Int
    private val packDoneId: Int

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attrs).build()
        routeReadyId = soundPool.load(context, R.raw.mb_route_ready, 1)
        turnId = soundPool.load(context, R.raw.mb_turn_prompt, 1)
        oledId = soundPool.load(context, R.raw.mb_oled_toggle, 1)
        packDoneId = soundPool.load(context, R.raw.mb_pack_done, 1)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            applySelectedLocale()
            tts?.setSpeechRate(0.96f)
            ttsReady = true
        } else if (!triedFallback) {
            triedFallback = true
            runCatching { tts?.shutdown() }
            tts = TextToSpeech(context, this)
        }
    }


    private fun applySelectedLocale() {
        val code = context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
            .getString("watch_language", "en").orEmpty().ifBlank { "en" }
        val res = tts?.setLanguage(Locale.forLanguageTag(code))
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.language = Locale.getDefault()
        }
    }

    // voiceMode: 0 = Voice + Chimes, 1 = Chimes only, 2 = Muted
    fun playOledChime(voiceMode: Int) {
        if (voiceMode == 2) return
        soundPool.play(oledId, 0.9f, 0.9f, 1, 0, 1.0f)
    }

    fun speakWithChime(message: String, voiceMode: Int, isRouteStart: Boolean = true) {
        if (voiceMode == 2) return
        pendingJob?.cancel()
        val id = if (isRouteStart) routeReadyId else turnId
        soundPool.play(id, 0.92f, 0.92f, 1, 0, 1.0f)
        if (voiceMode == 1 || !ttsReady) return
        pendingJob = scope.launch {
            delay(1150L)
            if (ttsReady) {
                applySelectedLocale()
                tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "wmb_${System.currentTimeMillis()}")
            }
        }
    }

    fun release() {
        pendingJob?.cancel()
        runCatching { tts?.shutdown() }
        runCatching { soundPool.release() }
    }
}
