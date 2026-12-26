package com.example.remasterai

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.remasterai.audio.MasteringPreset
import kotlin.math.roundToInt

private val BgTop = Color(0xFF191046)
private val BgMid = Color(0xFF0E2A57)
private val BgBottom = Color(0xFF0B4A5A)
private val CardBg = Color(0xFF0F1B33).copy(alpha = 0.72f)
private val CardBorder = Color(0xFF38BDF8).copy(alpha = 0.25f)
private val AccentCyan = Color(0xFF22D3EE)
private val AccentViolet = Color(0xFFC084FC)
private val AccentEmerald = Color(0xFF34D399)
private val TextMain = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFFCBD5E1)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgTop,
                    surface = CardBg,
                    primary = AccentCyan,
                    secondary = AccentEmerald,
                    tertiary = AccentViolet
                )
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(id = R.drawable.bg_mihar),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    // Lapisan gradasi gelap tipis agar foto tetap tampak jelas & teks nyaman dibaca
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0xFF090D1F).copy(alpha = 0.48f),
                                        Color(0xFF08192D).copy(alpha = 0.56f),
                                        Color(0xFF061E26).copy(alpha = 0.78f)
                                    )
                                )
                            )
                    )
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
        if (uri != null) vm.renderAndExport(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "Remaster AI Mihar",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = TextMain
            )
            Text(
                "Live EQ Preview • Studio mastering offline di HP",
                fontSize = 13.sp,
                color = AccentCyan
            )
        }

        // Kartu 1: Pilih File
        StudioCard {
            Text(state.sourceName, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(state.statusText, color = TextMuted, fontSize = 12.sp)

            state.analysis?.let { a ->
                Text(
                    "RMS: ${"%.1f".format(a.rmsDb)} dB  •  Peak: ${"%.1f".format(a.peakDb)} dB  •  Durasi: ${a.durationSec.roundToInt()} dtk",
                    color = AccentViolet,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Button(
                onClick = { pickAudio.launch(arrayOf("audio/*")) },
                enabled = !state.isProcessing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentCyan,
                    contentColor = Color(0xFF06202B)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Pilih Lagu (MP3 / WAV / M4A)", fontWeight = FontWeight.Bold)
            }
        }

        // Kartu 2: Pemutar Live (Preset & slider langsung berubah saat diputar!)
        if (state.analysis != null) {
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (state.liveEffectEnabled) "Mode: Efek LIVE Aktif" else "Mode: Lagu ASLI (Bypass)",
                        color = if (state.liveEffectEnabled) AccentEmerald else TextMuted,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        "${formatTime(state.positionMs)} / ${formatTime(state.durationMs)}",
                        color = AccentCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Slider(
                    value = state.positionMs.toFloat(),
                    onValueChange = { vm.seekTo(it.toInt()) },
                    valueRange = 0f..state.durationMs.coerceAtLeast(1).toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = AccentEmerald,
                        activeTrackColor = AccentEmerald,
                        inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { vm.togglePlayPause() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentViolet,
                            contentColor = Color(0xFF1A0A2E)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (state.isPlaying) "Pause" else "Play Live",
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedButton(
                        onClick = { vm.toggleLiveAb() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (state.liveEffectEnabled) "Cek Asli" else "Cek Efek",
                            color = TextMain,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Kartu 3: Preset Mastering (langsung ubah suara detik itu juga!)
        StudioCard {
            Text("Preset Mastering (Live)", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentCyan,
                                    contentColor = Color(0xFF06202B)
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text(preset.label, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        } else {
                            OutlinedButton(
                                onClick = { vm.selectPreset(preset) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text(preset.label, fontSize = 12.sp, color = TextMain) }
                        }
                    }
                }
            }
        }

        // Kartu 4: Fine-Tune DSP Sliders (live!)
        StudioCard {
            Text("Atur Selera Suara (Live)", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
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

        // Tombol Utama: Simpan Hasil Final (DSP Render -> WAV 16-bit)
        Button(
            onClick = { saveAudio.launch("remaster_mihar_${state.sourceName.substringBeforeLast('.')}.wav") },
            enabled = state.analysis != null && !state.isProcessing,
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentEmerald,
                contentColor = Color(0xFF052E1C)
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            Text(
                if (state.isProcessing) "Merender WAV..." else "Simpan Hasil Remaster (WAV)",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
            )
        }
    }
}

@Composable
private fun StudioCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardBg, RoundedCornerShape(18.dp))
            .border(1.dp, CardBorder, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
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
            Text(label, color = TextMain, fontSize = 13.sp)
            Text("${"%.1f".format(value)} $unit", color = AccentCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AccentCyan,
                activeTrackColor = AccentViolet,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f)
            )
        )
    }
}

private fun formatTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%02d:%02d".format(min, sec)
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) return c.getString(0)
    }
    return null
}
