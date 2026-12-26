package com.example.remasterai.audio

data class AudioAnalysis(
    val sampleRate: Int,
    val channels: Int,
    val durationSec: Float,
    val rmsDb: Float,
    val peakDb: Float,
    val crestFactorDb: Float,
    val lowEnergyRatio: Float,
    val midEnergyRatio: Float,
    val highEnergyRatio: Float
)

data class MasteringParams(
    val presetName: String = "AI Auto",
    val bassGainDb: Float = 1.5f,       // -6..+6 dB (Low Shelf 90 Hz)
    val midGainDb: Float = 0.5f,        // -6..+6 dB (Peaking 1.2 kHz)
    val airGainDb: Float = 2.0f,        // -6..+6 dB (High Shelf 9 kHz)
    val driveAmount: Float = 0.18f,     // 0..0.6 (Harmonic warmth / saturation)
    val compThresholdDb: Float = -14f,  // -24..-4 dB
    val stereoWidth: Float = 1.15f,     // 0.8..1.5
    val targetPeakDb: Float = -1.0f     // Brickwall limiter ceiling
)

enum class MasteringPreset(val label: String, val baseParams: MasteringParams) {
    AI_AUTO("AI Auto", MasteringParams("AI Auto")),
    BALANCED("Balanced", MasteringParams("Balanced", 1.2f, 0.3f, 1.8f, 0.15f, -14f, 1.12f, -1.0f)),
    VOCAL("Vocal Clarity", MasteringParams("Vocal Clarity", -0.5f, 1.8f, 2.5f, 0.12f, -16f, 1.05f, -1.0f)),
    WARM("Warm Analog", MasteringParams("Warm Analog", 2.4f, 0.4f, 0.6f, 0.32f, -13f, 1.18f, -1.2f)),
    LOUD("Streaming Loud", MasteringParams("Streaming Loud", 1.6f, 0.8f, 2.2f, 0.24f, -18f, 1.22f, -0.8f)),
    BASS("Bass Punch", MasteringParams("Bass Punch", 3.5f, -0.3f, 1.4f, 0.22f, -15f, 1.16f, -1.0f))
}
