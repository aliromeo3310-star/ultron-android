package com.ultron.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object UltronVoiceLock {
    private const val PREF_NAME = "ultron_voice_lock_prefs"
    private const val KEY_ENABLED = "voice_lock_enabled"
    private const val KEY_PRINT = "voice_print_vector"
    private const val SAMPLE_RATE = 16000
    private const val DURATION_MS = 2200
    private const val NUM_BANDS = 10
    private const val MATCH_THRESHOLD = 0.82

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ENABLED, false)
    fun setEnabled(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_ENABLED, enabled).apply()

    fun hasVoiceprint(ctx: Context): Boolean = !prefs(ctx).getString(KEY_PRINT, "").isNullOrBlank()

    fun clearVoiceprint(ctx: Context) {
        prefs(ctx).edit().remove(KEY_PRINT).putBoolean(KEY_ENABLED, false).apply()
    }

    private fun saveVector(ctx: Context, vec: DoubleArray) {
        val arr = JSONArray()
        vec.forEach { arr.put(it) }
        prefs(ctx).edit().putString(KEY_PRINT, arr.toString()).apply()
    }

    private fun loadVector(ctx: Context): DoubleArray? {
        val raw = prefs(ctx).getString(KEY_PRINT, "") ?: ""
        if (raw.isBlank()) return null
        return try {
            val arr = JSONArray(raw)
            DoubleArray(arr.length()) { i -> arr.getDouble(i) }
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun captureFeatureVector(): DoubleArray? = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return@withContext null
        val targetSamples = (SAMPLE_RATE * DURATION_MS) / 1000
        val bufferSize = maxOf(minBuf * 2, 4096)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        } catch (_: Exception) {
            return@withContext null
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext null
        }

        val samples = ShortArray(targetSamples)
        var offset = 0
        try {
            recorder.startRecording()
            val chunk = ShortArray(1024)
            while (offset < targetSamples) {
                val read = recorder.read(chunk, 0, minOf(chunk.size, targetSamples - offset))
                if (read > 0) {
                    System.arraycopy(chunk, 0, samples, offset, read)
                    offset += read
                } else if (read < 0) {
                    break
                }
            }
        } catch (_: Exception) {
            return@withContext null
        } finally {
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
        }

        if (offset < SAMPLE_RATE / 2) return@withContext null

        extractFeatures(samples, offset)
    }

    private fun extractFeatures(samples: ShortArray, count: Int): DoubleArray? {
        var energySum = 0.0
        var zcr = 0.0
        for (i in 0 until count) {
            val v = samples[i] / 32768.0
            energySum += v * v
            if (i > 0 && ((samples[i] >= 0 && samples[i - 1] < 0) || (samples[i] < 0 && samples[i - 1] >= 0))) {
                zcr += 1.0
            }
        }
        val rms = sqrt(energySum / count)
        if (rms < 0.008) return null // Too quiet / silence

        val zcrRate = zcr / count
        val windowSize = minOf(512, count)
        val hop = maxOf(256, windowSize / 2)
        val bandEnergies = DoubleArray(NUM_BANDS)
        var frames = 0

        // Goertzel-like multi-band magnitudes from 120Hz to 3400Hz
        val freqs = DoubleArray(NUM_BANDS) { i -> 150.0 + i * 320.0 }
        var start = 0
        while (start + windowSize <= count && frames < 40) {
            for (b in 0 until NUM_BANDS) {
                val omega = 2.0 * Math.PI * freqs[b] / SAMPLE_RATE
                var re = 0.0
                var im = 0.0
                for (n in 0 until windowSize) {
                    val w = 0.54 - 0.46 * cos(2.0 * Math.PI * n / (windowSize - 1))
                    val x = (samples[start + n] / 32768.0) * w
                    re += x * cos(omega * n)
                    im -= x * sin(omega * n)
                }
                bandEnergies[b] += sqrt(re * re + im * im)
            }
            frames++
            start += hop
        }

        if (frames == 0) return null
        val feature = DoubleArray(NUM_BANDS + 2)
        var maxBand = 1e-6
        for (b in 0 until NUM_BANDS) {
            val avg = bandEnergies[b] / frames
            feature[b] = avg
            if (avg > maxBand) maxBand = avg
        }
        for (b in 0 until NUM_BANDS) {
            feature[b] = feature[b] / maxBand
        }
        feature[NUM_BANDS] = minOf(1.0, zcrRate * 4.0)
        feature[NUM_BANDS + 1] = minOf(1.0, rms * 5.0)
        return feature
    }

    suspend fun enroll(ctx: Context): Pair<Boolean, String> {
        val vec = captureFeatureVector()
            ?: return false to "Could not hear enough voice. Speak clearly for 2 seconds and retry."
        saveVector(ctx, vec)
        return true to "Your voiceprint is saved on this phone."
    }

    suspend fun verify(ctx: Context): Pair<Boolean, Double> {
        val saved = loadVector(ctx) ?: return true to 1.0
        val current = captureFeatureVector() ?: return false to 0.0
        val sim = cosineSimilarity(saved, current)
        return (sim >= MATCH_THRESHOLD) to sim
    }

    private fun cosineSimilarity(a: DoubleArray, b: DoubleArray): Double {
        val len = minOf(a.size, b.size)
        var dot = 0.0
        var magA = 0.0
        var magB = 0.0
        for (i in 0 until len) {
            dot += a[i] * b[i]
            magA += a[i] * a[i]
            magB += b[i] * b[i]
        }
        val denom = sqrt(magA) * sqrt(magB)
        return if (denom > 1e-9) dot / denom else 0.0
    }
}
