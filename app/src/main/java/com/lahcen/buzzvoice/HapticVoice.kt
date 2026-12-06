package com.lahcen.buzzvoice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.HapticGenerator
import android.os.Bundle
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Two no-root ways to make sound with the vibration motor:
 *
 * 1. MOTOR  – build a vibration waveform ourselves (Vibrator API, 1 ms steps).
 * 2. AUDIO  – play speech as audio and let Android's HapticGenerator turn the
 *             audio into a haptic signal sent straight to the motor driver.
 *             Only works if the phone supports "audio-coupled haptics".
 */
class HapticVoice(context: Context) {
    private val app = context.applicationContext
    val vibrator: Vibrator = app.getSystemService(VibratorManager::class.java).defaultVibrator

    private val ttsReady = CompletableDeferred<Boolean>()
    private val tts = TextToSpeech(app) { status -> ttsReady.complete(status == TextToSpeech.SUCCESS) }

    val hasAmplitudeControl: Boolean get() = vibrator.hasAmplitudeControl()
    val audioHapticsAvailable: Boolean get() = runCatching { HapticGenerator.isAvailable() }.getOrDefault(false)
    val resonantHz: Float get() = runCatching { vibrator.resonantFrequency }.getOrDefault(Float.NaN)

    suspend fun synthesize(text: String, rate: Float, pitch: Float): File {
        check(ttsReady.await()) { "No text-to-speech engine available" }
        val file = File(app.cacheDir, "speech.wav")
        tts.setSpeechRate(rate)
        tts.setPitch(pitch)
        return suspendCancellableCoroutine { cont ->
            val id = "u" + System.nanoTime()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == id && cont.isActive) cont.resume(file)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == id && cont.isActive) {
                        cont.resumeWithException(IllegalStateException("Speech synthesis failed"))
                    }
                }
            })
            val r = tts.synthesizeToFile(text, Bundle(), file, id)
            if (r != TextToSpeech.SUCCESS && cont.isActive) {
                cont.resumeWithException(IllegalStateException("Speech synthesis failed"))
            }
        }
    }

    /** Method 1: play a waveform on the motor, in chunks to stay under Binder limits. */
    suspend fun playMotor(wave: MotorWaveform) {
        val attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA)
        val chunk = 4000
        try {
            var i = 0
            while (i < wave.timings.size) {
                val end = minOf(i + chunk, wave.timings.size)
                val t = wave.timings.copyOfRange(i, end)
                val a = wave.amplitudes.copyOfRange(i, end)
                vibrator.vibrate(VibrationEffect.createWaveform(t, a, -1), attrs)
                delay(t.sum())
                i = end
            }
        } finally {
            vibrator.cancel()
        }
    }

    /** Method 2 (and normal speaker playback): play a WAV, optionally with haptic generation. */
    suspend fun playAudio(file: File, speakerVolume: Float, withHaptics: Boolean) {
        val mp = MediaPlayer()
        var gen: HapticGenerator? = null
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setHapticChannelsMuted(!withHaptics)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            if (withHaptics) {
                check(audioHapticsAvailable) { "This phone doesn't support audio-coupled haptics" }
                val g = HapticGenerator.create(mp.audioSessionId)
                g.setEnabled(true)
                gen = g
            }
            mp.setVolume(speakerVolume, speakerVolume)
            suspendCancellableCoroutine<Unit> { cont ->
                mp.setOnCompletionListener { if (cont.isActive) cont.resume(Unit) }
                mp.setOnErrorListener { _, what, _ ->
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("Playback error $what"))
                    true
                }
                mp.start()
            }
        } finally {
            runCatching { mp.stop() }
            runCatching { gen?.release() }
            mp.release()
        }
    }

    fun writeTemp(name: String, audio: PcmAudio): File =
        File(app.cacheDir, name).also { WavIO.write(it, audio) }

    fun stopAll() {
        vibrator.cancel()
        tts.stop()
    }

    fun shutdown() {
        stopAll()
        tts.shutdown()
    }
}
