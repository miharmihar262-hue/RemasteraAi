package com.example.remasterai

import android.app.Application
import android.media.MediaPlayer
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.remasterai.audio.AudioAnalysis
import com.example.remasterai.audio.AudioAnalyzer
import com.example.remasterai.audio.AudioIo
import com.example.remasterai.audio.DecodedAudio
import com.example.remasterai.audio.MasteringParams
import com.example.remasterai.audio.MasteringPreset
import com.example.remasterai.audio.RemasterDspEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class RemasterUiState(
    val sourceUri: Uri? = null,
    val sourceName: String = "Belum ada lagu dipilih",
    val analysis: AudioAnalysis? = null,
    val selectedPreset: MasteringPreset = MasteringPreset.AI_AUTO,
    val params: MasteringParams = MasteringParams(),
    val isProcessing: Boolean = false,
    val statusText: String = "Pilih lagu (MP3 / WAV / M4A) untuk mulai remaster.",
    val hasRemaster: Boolean = false,
    val liveEffectEnabled: Boolean = true,
    val isPlaying: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0
)

class RemasterViewModel(application: Application) : AndroidViewModel(application) {

    private val _ui = MutableStateFlow(RemasterUiState())
    val ui: StateFlow<RemasterUiState> = _ui

    private var decoded: DecodedAudio? = null
    private var masteredFile: File? = null
    private var originalWavFile: File? = null
    private var player: MediaPlayer? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var progressJob: Job? = null

    fun loadSong(uri: Uri, displayName: String) {
        stopPlayback()
        _ui.value = _ui.value.copy(
            sourceUri = uri,
            sourceName = displayName,
            isProcessing = true,
            hasRemaster = false,
            liveEffectEnabled = true,
            positionMs = 0,
            durationMs = 0,
            statusText = "Membaca & menganalisis spektrum lagu..."
        )

        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val audio = AudioIo.decodeFromUri(getApplication(), uri)
                    val origFile = File(getApplication<Application>().cacheDir, "orig_preview.wav")
                    AudioIo.writeWav16(origFile, audio.samples, audio.sampleRate, audio.channels)
                    val analysis = AudioAnalyzer.analyze(audio.samples, audio.sampleRate, audio.channels)
                    Triple(audio, origFile, analysis)
                }
            }.onSuccess { (audio, origFile, analysis) ->
                decoded = audio
                originalWavFile = origFile
                val aiParams = AudioAnalyzer.recommendParams(analysis)
                _ui.value = _ui.value.copy(
                    analysis = analysis,
                    selectedPreset = MasteringPreset.AI_AUTO,
                    params = aiParams,
                    isProcessing = false,
                    durationMs = (analysis.durationSec * 1000f).toInt(),
                    statusText = "Siap! Tekan Play lalu ganti preset atau geser slider—suara langsung berubah."
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    isProcessing = false,
                    statusText = "Gagal membaca audio: ${err.message}"
                )
            }
        }
    }

    fun selectPreset(preset: MasteringPreset) {
        val currentAnalysis = _ui.value.analysis
        val nextParams = if (preset == MasteringPreset.AI_AUTO && currentAnalysis != null) {
            AudioAnalyzer.recommendParams(currentAnalysis)
        } else {
            preset.baseParams
        }
        _ui.value = _ui.value.copy(
            selectedPreset = preset,
            params = nextParams,
            liveEffectEnabled = true,
            statusText = "Preset aktif: ${preset.label} (Live)"
        )
        applyLiveEffects()
    }

    fun updateParams(update: (MasteringParams) -> MasteringParams) {
        _ui.value = _ui.value.copy(
            params = update(_ui.value.params),
            liveEffectEnabled = true
        )
        applyLiveEffects()
    }

    fun toggleLiveAb() {
        val next = !_ui.value.liveEffectEnabled
        _ui.value = _ui.value.copy(
            liveEffectEnabled = next,
            statusText = if (next) "Mode Live: Efek Remaster AKTIF" else "Mode Live: Lagu ASLI (Bypass)"
        )
        applyLiveEffects()
    }

    fun togglePlayPause() {
        if (_ui.value.isPlaying) {
            player?.pause()
            progressJob?.cancel()
            _ui.value = _ui.value.copy(isPlaying = false)
            return
        }
        val target = originalWavFile ?: return
        if (!target.exists()) return

        if (player == null) {
            createPlayer(target, _ui.value.positionMs)
        } else {
            player?.start()
            _ui.value = _ui.value.copy(isPlaying = true)
            startProgressTicker()
        }
    }

    fun seekTo(ms: Int) {
        val clamped = ms.coerceIn(0, _ui.value.durationMs.coerceAtLeast(1))
        _ui.value = _ui.value.copy(positionMs = clamped)
        player?.seekTo(clamped)
    }

    private fun createPlayer(target: File, startMs: Int) {
        releaseAudioEffects()
        player?.release()
        player = MediaPlayer().apply {
            setDataSource(target.absolutePath)
            setOnCompletionListener {
                progressJob?.cancel()
                _ui.value = _ui.value.copy(isPlaying = false, positionMs = 0)
            }
            prepare()
            val safeDuration = duration.coerceAtLeast(1)
            val safeStart = startMs.coerceIn(0, (safeDuration - 100).coerceAtLeast(0))
            if (safeStart > 0) seekTo(safeStart)
            attachLiveEffects(audioSessionId)
            start()
            _ui.value = _ui.value.copy(
                isPlaying = true,
                durationMs = safeDuration,
                positionMs = safeStart
            )
        }
        startProgressTicker()
    }

    private fun attachLiveEffects(sessionId: Int) {
        runCatching {
            equalizer = Equalizer(0, sessionId).apply { enabled = _ui.value.liveEffectEnabled }
        }
        runCatching {
            bassBoost = BassBoost(0, sessionId).apply { enabled = _ui.value.liveEffectEnabled }
        }
        runCatching {
            virtualizer = Virtualizer(0, sessionId).apply { enabled = _ui.value.liveEffectEnabled }
        }
        applyLiveEffects()
    }

    private fun applyLiveEffects() {
        val active = _ui.value.liveEffectEnabled
        val p = _ui.value.params

        runCatching {
            equalizer?.let { eq ->
                eq.enabled = active
                if (active) {
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    val bands = eq.numberOfBands.toInt()
                    for (b in 0 until bands) {
                        val centerHz = eq.getCenterFreq(b.toShort()) / 1000 // Hz
                        val gainDb = when {
                            centerHz <= 200 -> p.bassGainDb + p.driveAmount * 3f
                            centerHz <= 3000 -> p.midGainDb
                            else -> p.airGainDb
                        }
                        // 1 dB = 100 millibels, diperkuat sedikit agar perbedaan preset jelas terasa di speaker HP
                        val mb = (gainDb * 160f).toInt().coerceIn(minMb, maxMb)
                        eq.setBandLevel(b.toShort(), mb.toShort())
                    }
                }
            }
        }

        runCatching {
            bassBoost?.let { bb ->
                bb.enabled = active && p.bassGainDb > 0f
                val strength = ((p.bassGainDb / 6f).coerceIn(0f, 1f) * 750f).toInt().toShort()
                bb.setStrength(strength)
            }
        }

        runCatching {
            virtualizer?.let { vz ->
                vz.enabled = active && p.stereoWidth > 1.0f
                val strength = (((p.stereoWidth - 1.0f) / 0.5f).coerceIn(0f, 1f) * 850f).toInt().toShort()
                vz.setStrength(strength)
            }
        }
    }

    private fun releaseAudioEffects() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (isActive) {
                val p = player ?: break
                if (p.isPlaying) {
                    _ui.value = _ui.value.copy(positionMs = p.currentPosition)
                }
                delay(200L)
            }
        }
    }

    /**
     * Render file master final berkualitas tinggi (DSP 32-bit float -> WAV 16-bit)
     * lalu langsung simpan ke lokasi pilihan user.
     */
    fun renderAndExport(destUri: Uri) {
        val audio = decoded ?: return
        val params = _ui.value.params
        _ui.value = _ui.value.copy(isProcessing = true, statusText = "Merender file master WAV...")

        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val out = RemasterDspEngine.process(
                        audio.samples, audio.sampleRate, audio.channels, params
                    )
                    val outFile = File(getApplication<Application>().cacheDir, "remaster_output.wav")
                    AudioIo.writeWav16(outFile, out, audio.sampleRate, audio.channels)
                    getApplication<Application>().contentResolver.openOutputStream(destUri)?.use { stream ->
                        outFile.inputStream().use { inp -> inp.copyTo(stream) }
                    } ?: error("Tidak bisa membuka lokasi simpan.")
                    outFile
                }
            }.onSuccess { file ->
                masteredFile = file
                _ui.value = _ui.value.copy(
                    isProcessing = false,
                    hasRemaster = true,
                    statusText = "Berhasil disimpan sebagai WAV 16-bit!"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    isProcessing = false,
                    statusText = "Gagal menyimpan: ${err.message}"
                )
            }
        }
    }

    private fun stopPlayback() {
        progressJob?.cancel()
        releaseAudioEffects()
        player?.release()
        player = null
        _ui.value = _ui.value.copy(isPlaying = false)
    }

    override fun onCleared() {
        stopPlayback()
        super.onCleared()
    }
}
