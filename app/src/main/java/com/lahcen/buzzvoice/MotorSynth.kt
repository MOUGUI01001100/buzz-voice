package com.lahcen.buzzvoice

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class MotorStyle(val label: String, val hint: String) {
    PITCH("Pitch", "Follows the voice's pitch. Most 'voice-like'."),
    BRIGHT("Bright", "Follows the brightest frequency. Crisper consonants."),
    ENVELOPE("Envelope", "Only loudness. Motor buzzes at its own frequency.")
}

/** One-shot vibrator waveform: segment durations (ms) and amplitudes (0..255). */
class MotorWaveform(val timings: LongArray, val amplitudes: IntArray) {
    val durationMs: Long get() = timings.sum()
}

/**
 * Turns speech into a vibration pattern the public Android API can play.
 *
 * Android's Vibrator API only takes 1 ms steps, so the fastest on/off
 * pattern is ~500 Hz (the MacBook hack runs at 4000 Hz). We work out the
 * voice's pitch and loudness every 10 ms and drive the motor with a square
 * wave at that pitch.
 */
object MotorSynth {
    private const val FRAME_MS = 10

    fun fromSpeech(audio: PcmAudio, style: MotorStyle, gain: Float, maxHz: Float): MotorWaveform {
        val sr = audio.sampleRate
        val x = audio.samples
        val frameLen = (sr * FRAME_MS / 1000).coerceAtLeast(1)
        val frames = x.size / frameLen
        if (frames == 0) return MotorWaveform(longArrayOf(1), intArrayOf(0))

        val rms = FloatArray(frames)
        val freq = FloatArray(frames)
        for (f in 0 until frames) {
            val start = f * frameLen
            var sum = 0.0
            var zc = 0
            for (i in start until start + frameLen) {
                val v = x[i]
                sum += v * v
                if (i > start && (x[i - 1] < 0f) != (v < 0f)) zc++
            }
            rms[f] = sqrt(sum / frameLen).toFloat()
            val zcHz = zc * 1000f / (2f * FRAME_MS)
            freq[f] = when (style) {
                MotorStyle.PITCH -> estimatePitch(x, start, sr).let { if (it > 0f) it else zcHz }
                MotorStyle.BRIGHT -> zcHz
                MotorStyle.ENVELOPE -> 0f
            }
        }

        val peak = (rms.maxOrNull() ?: 0f).coerceAtLeast(1e-6f)
        val gate = 0.05f
        val perMs = IntArray(frames * FRAME_MS)
        var phase = 0.0
        for (ms in perMs.indices) {
            val fpos = ms / FRAME_MS.toFloat()
            val f0 = fpos.toInt().coerceAtMost(frames - 1)
            val f1 = (f0 + 1).coerceAtMost(frames - 1)
            val t = fpos - f0
            val level = (rms[f0] * (1 - t) + rms[f1] * t) / peak
            if (level < gate) {
                perMs[ms] = 0
                continue
            }
            val amp = (sqrt(level) * gain * 255f).coerceIn(1f, 255f).toInt()
            if (style == MotorStyle.ENVELOPE) {
                perMs[ms] = amp
                continue
            }
            val hz = freq[f0].coerceIn(40f, maxHz)
            phase += hz / 1000.0
            perMs[ms] = if (phase - floor(phase) < 0.5) amp else 0
        }
        return compress(perMs)
    }

    /** Exponential square-wave sweep, to hear the motor's range. */
    fun sweep(fromHz: Float, toHz: Float, seconds: Float, gain: Float): MotorWaveform {
        val total = (seconds * 1000).toInt()
        val amp = (gain * 160f).coerceIn(1f, 255f).toInt()
        val out = IntArray(total)
        var phase = 0.0
        for (ms in 0 until total) {
            val p = ms / total.toDouble()
            val hz = fromHz * (toHz / fromHz).toDouble().pow(p)
            phase += hz / 1000.0
            out[ms] = if (phase - floor(phase) < 0.5) amp else 0
        }
        return compress(out)
    }

    /** Sine sweep as audio, for the audio-coupled haptics path. */
    fun audioSweep(fromHz: Float, toHz: Float, seconds: Float, sampleRate: Int = 48000): PcmAudio {
        val n = (seconds * sampleRate).toInt()
        val out = FloatArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val p = i / n.toDouble()
            val hz = fromHz * (toHz / fromHz).toDouble().pow(p)
            phase += 2 * PI * hz / sampleRate
            out[i] = (0.9 * sin(phase)).toFloat()
        }
        return PcmAudio(out, sampleRate)
    }

    /** Autocorrelation pitch estimate (70–400 Hz). Returns 0 if unvoiced. */
    private fun estimatePitch(x: FloatArray, start: Int, sr: Int): Float {
        val win = (sr * 0.03).toInt()
        val minLag = sr / 400
        val maxLag = sr / 70
        if (start + win + maxLag > x.size) return 0f
        var energy = 0.0
        for (i in 0 until win) energy += x[start + i] * x[start + i]
        if (energy < 1e-5) return 0f
        var best = 0.0
        var bestLag = 0
        for (lag in minLag..maxLag) {
            var s = 0.0
            for (i in 0 until win) s += x[start + i] * x[start + i + lag]
            if (s > best) {
                best = s
                bestLag = lag
            }
        }
        return if (bestLag > 0 && best / energy > 0.35) sr.toFloat() / bestLag else 0f
    }

    /** Merge runs of equal amplitude into single segments. */
    private fun compress(samples: IntArray): MotorWaveform {
        val t = ArrayList<Long>()
        val a = ArrayList<Int>()
        var i = 0
        while (i < samples.size) {
            var j = i
            while (j < samples.size && samples[j] == samples[i]) j++
            t.add((j - i).toLong())
            a.add(samples[i])
            i = j
        }
        if (t.isEmpty()) {
            t.add(1L)
            a.add(0)
        }
        return MotorWaveform(t.toLongArray(), a.toIntArray())
    }
}
