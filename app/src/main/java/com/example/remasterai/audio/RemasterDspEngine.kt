package com.example.remasterai.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Mesin DSP mastering ringan (zero external native bloat) yang menjalankan:
 * 1. High-Pass Filter 28 Hz (pembersih rumble / DC offset)
 * 2. 3-Band Biquad EQ (Low Shelf 90 Hz, Peaking 1.2 kHz, High Shelf 9 kHz)
 * 3. Soft-Knee Compressor + Harmonic Exciter (tanh warmth)
 * 4. Mid/Side Stereo Widener
 * 5. Brickwall Soft Limiter + Peak Normalization
 */
object RemasterDspEngine {

    private class Biquad {
        var b0 = 1.0; var b1 = 0.0; var b2 = 0.0
        var a1 = 0.0; var a2 = 0.0
        private var z1 = 0.0; private var z2 = 0.0

        fun process(x: Float): Float {
            val out = b0 * x + z1
            z1 = b1 * x - a1 * out + z2
            z2 = b2 * x - a2 * out
            return out.toFloat()
        }

        companion object {
            fun highPass(sr: Int, freq: Double, q: Double = 0.707): Biquad {
                val w0 = 2.0 * PI * freq / sr
                val alpha = sin(w0) / (2.0 * q)
                val cosW0 = cos(w0)
                val a0 = 1.0 + alpha
                return Biquad().apply {
                    b0 = ((1.0 + cosW0) / 2.0) / a0
                    b1 = -(1.0 + cosW0) / a0
                    b2 = ((1.0 + cosW0) / 2.0) / a0
                    a1 = (-2.0 * cosW0) / a0
                    a2 = (1.0 - alpha) / a0
                }
            }

            fun lowShelf(sr: Int, freq: Double, gainDb: Double, q: Double = 0.707): Biquad {
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * freq / sr
                val cosW0 = cos(w0)
                val alpha = sin(w0) / (2.0 * q)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                val a0 = (a + 1) + (a - 1) * cosW0 + twoSqrtAAlpha
                return Biquad().apply {
                    b0 = (a * ((a + 1) - (a - 1) * cosW0 + twoSqrtAAlpha)) / a0
                    b1 = (2 * a * ((a - 1) - (a + 1) * cosW0)) / a0
                    b2 = (a * ((a + 1) - (a - 1) * cosW0 - twoSqrtAAlpha)) / a0
                    a1 = (-2 * ((a - 1) + (a + 1) * cosW0)) / a0
                    a2 = ((a + 1) + (a - 1) * cosW0 - twoSqrtAAlpha) / a0
                }
            }

            fun peaking(sr: Int, freq: Double, gainDb: Double, q: Double = 1.0): Biquad {
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * freq / sr
                val cosW0 = cos(w0)
                val alpha = sin(w0) / (2.0 * q)
                val a0 = 1.0 + alpha / a
                return Biquad().apply {
                    b0 = (1.0 + alpha * a) / a0
                    b1 = (-2.0 * cosW0) / a0
                    b2 = (1.0 - alpha * a) / a0
                    a1 = (-2.0 * cosW0) / a0
                    a2 = (1.0 - alpha / a) / a0
                }
            }

            fun highShelf(sr: Int, freq: Double, gainDb: Double, q: Double = 0.707): Biquad {
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * freq / sr
                val cosW0 = cos(w0)
                val alpha = sin(w0) / (2.0 * q)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                val a0 = (a + 1) - (a - 1) * cosW0 + twoSqrtAAlpha
                return Biquad().apply {
                    b0 = (a * ((a + 1) + (a - 1) * cosW0 + twoSqrtAAlpha)) / a0
                    b1 = (-2 * a * ((a - 1) + (a + 1) * cosW0)) / a0
                    b2 = (a * ((a + 1) + (a - 1) * cosW0 - twoSqrtAAlpha)) / a0
                    a1 = (2 * ((a - 1) - (a + 1) * cosW0)) / a0
                    a2 = ((a + 1) - (a - 1) * cosW0 - twoSqrtAAlpha) / a0
                }
            }
        }
    }

    fun process(
        input: FloatArray,
        sampleRate: Int,
        channels: Int,
        params: MasteringParams
    ): FloatArray {
        val output = FloatArray(input.size)
        val frames = input.size / channels

        val hp = Array(channels) { Biquad.highPass(sampleRate, 28.0) }
        val low = Array(channels) { Biquad.lowShelf(sampleRate, 90.0, params.bassGainDb.toDouble()) }
        val mid = Array(channels) { Biquad.peaking(sampleRate, 1200.0, params.midGainDb.toDouble(), 1.0) }
        val high = Array(channels) { Biquad.highShelf(sampleRate, 9000.0, params.airGainDb.toDouble()) }

        // Kompresor ringan (RMS envelope follower)
        val thresholdLin = 10.0.pow(params.compThresholdDb / 20.0).toFloat()
        val ratio = 2.8f
        val attackCoeff = exp(-1.0 / (0.012 * sampleRate)).toFloat()
        val releaseCoeff = exp(-1.0 / (0.140 * sampleRate)).toFloat()
        var env = 0f

        val drive = 1f + params.driveAmount * 2.2f
        val normDrive = tanh(drive.toDouble()).toFloat().coerceAtLeast(1e-4f)

        val frameBuf = FloatArray(channels)
        var maxPeak = 1e-6f

        for (f in 0 until frames) {
            var framePeak = 0f
            for (c in 0 until channels) {
                var s = input[f * channels + c]
                s = hp[c].process(s)
                s = low[c].process(s)
                s = mid[c].process(s)
                s = high[c].process(s)

                // Harmonic warmth (saturasi analog halus)
                if (params.driveAmount > 0.01f) {
                    s = tanh((s * drive).toDouble()).toFloat() / normDrive
                }

                frameBuf[c] = s
                val a = abs(s)
                if (a > framePeak) framePeak = a
            }

            // Envelope follower untuk kompresi stereo-linked
            val coeff = if (framePeak > env) attackCoeff else releaseCoeff
            env = coeff * env + (1f - coeff) * framePeak

            val compGain = if (env > thresholdLin) {
                val compressed = thresholdLin + (env - thresholdLin) / ratio
                (compressed / env).coerceIn(0.25f, 1.0f)
            } else {
                1.0f
            }

            // Stereo Mid/Side Widener
            if (channels >= 2) {
                val l = frameBuf[0] * compGain
                val r = frameBuf[1] * compGain
                val m = 0.5f * (l + r)
                val side = 0.5f * (l - r) * params.stereoWidth
                val outL = m + side
                val outR = m - side
                output[f * channels] = outL
                output[f * channels + 1] = outR
                maxPeak = maxOf(maxPeak, abs(outL), abs(outR))
            } else {
                val outM = frameBuf[0] * compGain
                output[f * channels] = outM
                maxPeak = maxOf(maxPeak, abs(outM))
            }
        }

        // Normalisasi + Brickwall Soft Limiter ke target ceiling (-1.0 dBTP default)
        val ceiling = 10.0.pow(params.targetPeakDb / 20.0).toFloat()
        val makeupGain = (ceiling / maxPeak).coerceIn(0.5f, 4.0f)

        for (i in output.indices) {
            val boosted = output[i] * makeupGain
            output[i] = boosted.coerceIn(-ceiling, ceiling)
        }

        return output
    }
}
