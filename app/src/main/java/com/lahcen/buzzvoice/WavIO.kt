package com.lahcen.buzzvoice

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Mono audio, samples in -1..1. */
class PcmAudio(val samples: FloatArray, val sampleRate: Int)

object WavIO {

    fun read(file: File): PcmAudio {
        val bytes = file.readBytes()
        require(bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") {
            "Speech file is not a WAV file"
        }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var channels = 1
        var rate = 22050
        var bits = 16
        var dataStart = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = bb.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt ") {
                channels = bb.getShort(body + 2).toInt().coerceAtLeast(1)
                rate = bb.getInt(body + 4)
                bits = bb.getShort(body + 14).toInt()
            } else if (id == "data") {
                dataStart = body
                // Streaming TTS engines sometimes write 0 or a bogus size.
                dataLen = if (size <= 0 || body + size > bytes.size) bytes.size - body else size
                break
            }
            if (size < 0) break
            pos = body + size + (size and 1)
        }
        require(dataStart >= 0) { "No audio data in speech file" }
        require(bits == 16) { "Unsupported WAV format ($bits-bit)" }

        val frameBytes = 2 * channels
        val n = dataLen / frameBytes
        val out = FloatArray(n)
        for (i in 0 until n) {
            var s = 0f
            for (c in 0 until channels) {
                s += bb.getShort(dataStart + i * frameBytes + c * 2) / 32768f
            }
            out[i] = s / channels
        }
        return PcmAudio(out, rate)
    }

    fun write(file: File, audio: PcmAudio) {
        val n = audio.samples.size
        val rate = audio.sampleRate
        val bb = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + n * 2)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1)              // PCM
        bb.putShort(1)              // mono
        bb.putInt(rate)
        bb.putInt(rate * 2)         // byte rate
        bb.putShort(2)              // block align
        bb.putShort(16)             // bits
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(n * 2)
        for (s in audio.samples) {
            bb.putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        }
        file.writeBytes(bb.array())
    }
}
