package com.example.remasterai

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.remasterai.audio.MasteringPreset
import kotlin.math.roundToInt

private val DarkBg = Color(0xFF0E1117)
private val CardBg = Color(0xFF171C26)
private val Accent = Color(0xFF4F9CF9)
private val AccentGreen = Color(0xFF2ECC71)
private val TextMuted = Color(0xFF9AA4B2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = DarkBg,
                    surface = CardBg,
                    primary = Accent,
                    secondary = AccentGreen
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = DarkBg) {
                    RemasterScreen()
                }
            }
        }
    }
}

@Composable
fun RemasterScreen(vm: RemasterViewModel = viewModel()) {
    val state by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val pickAudio = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = queryDisplayName(context, uri) ?: "audio_input"
            vm.loadSong(uri, name)
        }
    }

    val saveAudio = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri: Uri? ->
        if (uri != null) vm.exportToUri(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            "RemasterAI Studio",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Text(
            "Engine DSP ringan + AI Auto-Analyzer offline",
            fontSize = 13.sp,
            color = TextMuted
        )

        // Kartu Pilih File
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(state.sourceName, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(state.statusText, color = TextMuted, fontSize = 12.sp)

                state.analysis?.let { a ->
                    Text(
                        "RMS: ${"%.1f".format(a.rmsDb)} dB  •  Peak: ${"%.1f".format(a.peakDb)} dB  •  Durasi: ${a.durationSec.roundToInt()} dtk",
                        color = Accent,
                        fontSize = 12.sp
                    )
                }

                Button(
                    onClick = { pickAudio.launch(arrayOf("audio/*")) },
                    enabled = !state.isProcessing,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Pilih Lagu (MP3 / WAV / M4A)")
                }
            }
        }

        // Preset Pilihan
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Preset Mastering", color = Color.White, fontWeight = FontWeight.SemiBold)
                MasteringPreset.entries.chunked(2).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { preset ->
                            val selected = preset == state.selectedPreset
                            if (selected) {
                                Button(
                                    onClick = { vm.selectPreset(preset) },
                                    modifier = Modifier.weight(1f)
                                ) { Text(preset.label, fontSize = 12.sp) }
                            } else {
                                OutlinedButton(
                                    onClick = { vm.selectPreset(preset) },
                                    modifier = Modifier.weight(1f)
                                ) { Text(preset.label, fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }

        // Fine-tune DSP Sliders
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Fine-Tune DSP", color = Color.White, fontWeight = FontWeight.SemiBold)
                ParamSlider("Bass (90 Hz)", state.params.bassGainDb, -6f..6f, "dB") { v ->
                    vm.updateParams { it.copy(bassGainDb = v) }
                }
                ParamSlider("Mid / Vokal", state.params.midGainDb, -6f..6f, "dB") { v ->
                    vm.updateParams { it.copy(midGainDb = v) }
                }
                ParamSlider("Air / Treble", state.params.airGainDb, -6f..6f, "dB") { v ->
                    vm.updateParams { it.copy(airGainDb = v) }
                }
                ParamSlider("Warmth / Drive", state.params.driveAmount, 0f..0.6f, "") { v ->
                    vm.updateParams { it.copy(driveAmount = v) }
                }
                ParamSlider("Stereo Width", state.params.stereoWidth, 0.8f..1.5f, "x") { v ->
                    vm.updateParams { it.copy(stereoWidth = v) }
                }
            }
        }

        Button(
            onClick = { vm.runRemaster() },
            enabled = state.analysis != null && !state.isProcessing,
            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                if (state.isProcessing) "Memproses..." else "Remaster Sekarang",
                color = Color.Black,
                fontWeight = FontWeight.Bold
            )
        }

        // A/B Preview & Export
        if (state.hasRemaster) {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("A/B Compare & Export", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { vm.switchAb(false) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (!state.playingMaster) "● Asli" else "Asli")
                        }
                        Button(
                            onClick = { vm.switchAb(true) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (state.playingMaster) "● Remaster" else "Remaster")
                        }
                    }
                    Button(
                        onClick = { vm.togglePlayPause() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (state.isPlaying) "Pause Preview" else "Play Preview")
                    }
                    OutlinedButton(
                        onClick = { saveAudio.launch("remastered_${state.sourceName.substringBeforeLast('.')}.wav") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Simpan Hasil (WAV 16-bit)")
                    }
                }
            }
        }
    }
}

@Composable
private fun ParamSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    onChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = Color.White, fontSize = 13.sp)
            Text("${"%.1f".format(value)} $unit", color = Accent, fontSize = 13.sp)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) return c.getString(0)
    }
    return null
}
