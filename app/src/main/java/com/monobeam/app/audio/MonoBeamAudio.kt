package com.monobeam.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.monobeam.app.R
import com.monobeam.app.data.MonoBeamStore
import com.monobeam.app.data.VoiceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

enum class MonoChime { ROUTE_READY, TURN_PROMPT, REROUTE, OLED_TOGGLE, ARRIVE, PACK_DONE }

class MonoBeamAudio(
    private val context: Context,
    private val store: MonoBeamStore
) : TextToSpeech.OnInitListener {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = TextToSpeech(context, this)
    private var ttsReady = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pendingSpeechJob: Job? = null
    private val soundPool: SoundPool
    private val soundIds = mutableMapOf<MonoChime, Int>()

    private val focusRequest: AudioFocusRequest? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .build()
    } else null

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(attrs).build()
        soundIds[MonoChime.ROUTE_READY] = soundPool.load(context, R.raw.mb_route_ready, 1)
        soundIds[MonoChime.TURN_PROMPT] = soundPool.load(context, R.raw.mb_turn_prompt, 1)
        soundIds[MonoChime.REROUTE] = soundPool.load(context, R.raw.mb_reroute, 1)
        soundIds[MonoChime.OLED_TOGGLE] = soundPool.load(context, R.raw.mb_oled_toggle, 1)
        soundIds[MonoChime.ARRIVE] = soundPool.load(context, R.raw.mb_arrive, 1)
        soundIds[MonoChime.PACK_DONE] = soundPool.load(context, R.raw.mb_pack_done, 1)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            applySelectedLocale()
            tts?.setSpeechRate(0.96f)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { abandonFocus() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { abandonFocus() }
            })
            ttsReady = true
        }
    }


    private fun applySelectedLocale() {
        val code = store.appLanguage.value.ifBlank { "en" }
        val loc = Locale.forLanguageTag(code)
        val res = tts?.setLanguage(loc)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.language = Locale.getDefault()
        }
    }

    fun playChime(chime: MonoChime, vibrate: Boolean = true) {
        if (store.voiceMode.value == VoiceMode.MUTED) return
        soundIds[chime]?.let { id ->
            soundPool.play(id, 0.92f, 0.92f, 1, 0, 1.0f)
        }
        if (vibrate) pulseHaptic(chime)
    }

    fun speak(message: String, chimeFirst: MonoChime? = null) {
        val mode = store.voiceMode.value
        if (mode == VoiceMode.MUTED) return
        pendingSpeechJob?.cancel()
        if (chimeFirst != null) {
            playChime(chimeFirst, vibrate = true)
        }
        if (mode == VoiceMode.CHIMES_ONLY || !ttsReady) return

        pendingSpeechJob = scope.launch {
            // Let the stereo glass chime ring cleanly BEFORE voice starts (zero chaotic overlap)
            if (chimeFirst != null) delay(1150L)
            if (store.voiceMode.value == VoiceMode.VOICE_AND_CHIMES && ttsReady) {
                requestFocus()
                applySelectedLocale()
                tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "mb_${System.currentTimeMillis()}")
            }
        }
    }

    private fun pulseHaptic(chime: MonoChime) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return

        val pattern = when (chime) {
            MonoChime.TURN_PROMPT -> longArrayOf(0, 45, 70, 45)
            MonoChime.ARRIVE -> longArrayOf(0, 60, 80, 60, 80, 110)
            MonoChime.REROUTE -> longArrayOf(0, 35, 60, 35)
            else -> longArrayOf(0, 30)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
    }

    private fun requestFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.requestAudioFocus(focusRequest)
        }
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest)
        }
    }
}
