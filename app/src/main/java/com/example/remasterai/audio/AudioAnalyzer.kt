package com.example.remasterai.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Menganalisis karakteristik spektrum dan dinamika audio secara ringan (tanpa FFT besar).
 * Menghasilkan rekomendasi parameter mastering otomatis ("AI Auto") yang siap dieksekusi DSP.
 */
object AudioAnalyzer {

    fun analyze(
        samples: FloatArray,
        sampleRate: Int,
        channels: Int
    ): AudioAnalysis {
        if (samples.isEmpty()) {
            return AudioAnalysis(sampleRate, channels, 0f, -60f, -60f, 0f, 0.33f, 0.34f, 0.33f)
        }

        val frameCount = samples.size / channels
        val durationSec = frameCount.toFloat() / sampleRate.toFloat()

        // Hitung RMS dan Peak dengan sampling cepat
        var sumSq = 0.0
        var peak = 0f
        var lowSumSq = 0.0
        var midSumSq = 0.0
        var highSumSq = 0.0

        // Filter 1-pole sederhana untuk estimasi rasio energi Low / Mid / High
        val lpLowAlpha = (2.0 * Math.PI * 250.0 / sampleRate).coerceIn(0.001, 0.5).toFloat()
        val lpMidAlpha = (2.0 * Math.PI * 3500.0 / sampleRate).coerceIn(0.01, 0.95).toFloat()
        var lowState = 0f
        var midLpState = 0f

        var i = 0
        while (i < frameCount) {
            val idx = i * channels
            val mono = if (channels >= 2) {
                0.5f * (samples[idx] + samples[idx + 1])
            } else {
                samples[idx]
            }

            val absVal = abs(mono)
            if (absVal > peak) peak = absVal
            sumSq += mono * mono

            lowState += lpLowAlpha * (mono - lowState)
            midLpState += lpMidAlpha * (mono - midLpState)

            val low = lowState
            val mid = midLpState - lowState
            val high = mono - midLpState

            lowSumSq += low * low
            midSumSq += mid * mid
            highSumSq += high * high

            i++
        }

        val rms = sqrt((sumSq / frameCount).coerceAtLeast(1e-12)).toFloat()
        val rmsDb = (20.0 * log10(rms.coerceAtLeast(1e-6f))).toFloat()
        val peakDb = (20.0 * log10(peak.coerceAtLeast(1e-6f))).toFloat()
        val crestFactorDb = (peakDb - rmsDb).coerceAtLeast(0f)

        val totalBandEnergy = (lowSumSq + midSumSq + highSumSq).coerceAtLeast(1e-12)
        val lowRatio = (lowSumSq / totalBandEnergy).toFloat()
        val midRatio = (midSumSq / totalBandEnergy).toFloat()
        val highRatio = (highSumSq / totalBandEnergy).toFloat()

        return AudioAnalysis(
            sampleRate = sampleRate,
            channels = channels,
            durationSec = durationSec,
            rmsDb = rmsDb,
            peakDb = peakDb,
            crestFactorDb = crestFactorDb,
            lowEnergyRatio = lowRatio,
            midEnergyRatio = midRatio,
            highEnergyRatio = highRatio
        )
    }

    /**
     * AI Auto-Mastering Advisor (Heuristik Ringan).
     * Di versi produksi, fungsi ini bisa diganti pemanggilan model LiteRT/TFLite INT8
     * yang menerima vektor 8 angka AudioAnalysis dan mengembalikan MasteringParams.
     */
    fun recommendParams(analysis: AudioAnalysis): MasteringParams {
        val bassGain = when {
            analysis.lowEnergyRatio < 0.28f -> 2.8f
            analysis.lowEnergyRatio < 0.36f -> 1.4f
            analysis.lowEnergyRatio > 0.52f -> -1.2f
            else -> 0.4f
        }

        val midGain = when {
            analysis.midEnergyRatio < 0.30f -> 1.4f
            analysis.midEnergyRatio > 0.52f -> -0.8f
            else -> 0.3f
        }

        val airGain = when {
            analysis.highEnergyRatio < 0.14f -> 3.0f
            analysis.highEnergyRatio < 0.22f -> 1.8f
            analysis.highEnergyRatio > 0.35f -> -0.6f
            else -> 1.0f
        }

        val compThreshold = when {
            analysis.crestFactorDb > 14f -> -18f
            analysis.crestFactorDb > 10f -> -15f
            else -> -11f
        }

        val drive = when {
            analysis.rmsDb < -18f -> 0.26f
            analysis.rmsDb < -12f -> 0.18f
            else -> 0.10f
        }

        val stereoWidth = if (analysis.channels >= 2) 1.18f else 1.0f

        return MasteringParams(
            presetName = "AI Auto",
            bassGainDb = bassGain,
            midGainDb = midGain,
            airGainDb = airGain,
            driveAmount = drive,
            compThresholdDb = compThreshold,
            stereoWidth = stereoWidth,
            targetPeakDb = -1.0f
        )
    }
}
