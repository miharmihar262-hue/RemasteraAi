package com.example.remasterai

import android.app.Application
import android.media.MediaPlayer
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
    val statusText: String = "Pilih file lagu (MP3 / WAV / M4A) untuk mulai remaster.",
    val hasRemaster: Boolean = false,
    val playingMaster: Boolean = true,
    val isPlaying: Boolean = false
)

class RemasterViewModel(application: Application) : AndroidViewModel(application) {

    private val _ui = MutableStateFlow(RemasterUiState())
    val ui: StateFlow<RemasterUiState> = _ui

    private var decoded: DecodedAudio? = null
    private var masteredFile: File? = null
    private var originalWavFile: File? = null
    private var player: MediaPlayer? = null

    fun loadSong(uri: Uri, displayName: String) {
        stopPlayback()
        _ui.value = _ui.value.copy(
            sourceUri = uri,
            sourceName = displayName,
            isProcessing = true,
            hasRemaster = false,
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
                    statusText = "Analisis AI selesai! Tekan Remaster Sekarang."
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
        _ui.value = _ui.value.copy(selectedPreset = preset, params = nextParams)
    }

    fun updateParams(update: (MasteringParams) -> MasteringParams) {
        _ui.value = _ui.value.copy(params = update(_ui.value.params))
    }

    fun runRemaster() {
        val audio = decoded ?: return
        val params = _ui.value.params
        stopPlayback()
        _ui.value = _ui.value.copy(isProcessing = true, statusText = "Memproses remaster DSP...")

        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val out = RemasterDspEngine.process(
                        audio.samples, audio.sampleRate, audio.channels, params
                    )
                    val outFile = File(getApplication<Application>().cacheDir, "remaster_output.wav")
                    AudioIo.writeWav16(outFile, out, audio.sampleRate, audio.channels)
                    outFile
                }
            }.onSuccess { file ->
                masteredFile = file
                _ui.value = _ui.value.copy(
                    isProcessing = false,
                    hasRemaster = true,
                    playingMaster = true,
                    statusText = "Remaster selesai! Gunakan toggle A/B untuk membandingkan."
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    isProcessing = false,
                    statusText = "Gagal memproses remaster: ${err.message}"
                )
            }
        }
    }

    fun togglePlayPause() {
        if (_ui.value.isPlaying) {
            player?.pause()
            _ui.value = _ui.value.copy(isPlaying = false)
            return
        }
        val target = if (_ui.value.playingMaster) masteredFile else originalWavFile
        if (target == null || !target.exists()) return

        if (player == null) {
            player = MediaPlayer().apply {
                setDataSource(target.absolutePath)
                setOnCompletionListener {
                    _ui.value = _ui.value.copy(isPlaying = false)
                }
                prepare()
            }
        }
        player?.start()
        _ui.value = _ui.value.copy(isPlaying = true)
    }

    fun switchAb(playMaster: Boolean) {
        val currentPos = player?.currentPosition ?: 0
        val wasPlaying = _ui.value.isPlaying
        stopPlayback()
        _ui.value = _ui.value.copy(playingMaster = playMaster)

        val target = if (playMaster) masteredFile else originalWavFile
        if (target != null && target.exists()) {
            player = MediaPlayer().apply {
                setDataSource(target.absolutePath)
                setOnCompletionListener { _ui.value = _ui.value.copy(isPlaying = false) }
                prepare()
                seekTo(currentPos)
                if (wasPlaying) start()
            }
            _ui.value = _ui.value.copy(isPlaying = wasPlaying)
        }
    }

    fun exportToUri(destUri: Uri) {
        val src = masteredFile ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(destUri)?.use { out ->
                        src.inputStream().use { inp -> inp.copyTo(out) }
                    } ?: error("Tidak bisa membuka lokasi simpan.")
                }
            }.onSuccess {
                _ui.value = _ui.value.copy(statusText = "Berhasil disimpan sebagai WAV 16-bit!")
            }.onFailure { err ->
                _ui.value = _ui.value.copy(statusText = "Gagal menyimpan: ${err.message}")
            }
        }
    }

    private fun stopPlayback() {
        player?.release()
        player = null
        _ui.value = _ui.value.copy(isPlaying = false)
    }

    override fun onCleared() {
        stopPlayback()
        super.onCleared()
    }
}
