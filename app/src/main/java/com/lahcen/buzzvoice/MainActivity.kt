@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.lahcen.buzzvoice

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var engine: HapticVoice

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        engine = HapticVoice(this)
        setContent { BuzzTheme { BuzzScreen(engine) } }
    }

    override fun onDestroy() {
        engine.shutdown()
        super.onDestroy()
    }
}

// ---------- Theme ----------

private val Bg = Color(0xFF0A0B0E)
private val Card = Color(0xFF14161B)
private val Muted = Color(0xFF9AA0AD)
private val Good = Color(0xFF7FD6A4)
private val Bad = Color(0xFFFF8A80)

private val Scheme = darkColorScheme(
    primary = Color(0xFF9DB8FF),
    onPrimary = Color(0xFF0B1630),
    secondaryContainer = Color(0xFF26324D),
    onSecondaryContainer = Color(0xFFDCE4FF),
    background = Bg,
    surface = Card,
    surfaceVariant = Color(0xFF1C1F26),
    onSurface = Color(0xFFE8EAF0),
    onSurfaceVariant = Muted,
    outline = Color(0xFF3A3F4B),
)

@Composable
fun BuzzTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}

// ---------- Screen ----------

enum class Mode(val label: String) { MOTOR("Motor direct"), AUDIO("Audio‑haptic") }

@Composable
fun BuzzScreen(engine: HapticVoice) {
    val scope = rememberCoroutineScope()

    var text by rememberSaveable { mutableStateOf("Hello Lahcen. This voice is coming from the vibration motor.") }
    var mode by rememberSaveable { mutableStateOf(Mode.MOTOR) }
    var style by rememberSaveable { mutableStateOf(MotorStyle.PITCH) }
    var rate by rememberSaveable { mutableFloatStateOf(0.85f) }
    var pitch by rememberSaveable { mutableFloatStateOf(1.0f) }
    var gain by rememberSaveable { mutableFloatStateOf(1.5f) }
    var maxHz by rememberSaveable { mutableFloatStateOf(500f) }
    var speakerVol by rememberSaveable { mutableFloatStateOf(0.0f) }

    var status by remember { mutableStateOf("Ready") }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }

    val amp = remember { engine.hasAmplitudeControl }
    val audioHaptics = remember { engine.audioHapticsAvailable }
    val resonant = remember { engine.resonantHz }

    fun launchTask(label: String, block: suspend () -> Unit) {
        val previous = job
        job = scope.launch {
            previous?.cancelAndJoin()
            busy = true
            status = label
            try {
                block()
                status = "Done"
            } catch (e: CancellationException) {
                status = "Stopped"
                throw e
            } catch (e: Exception) {
                status = "Error: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun stop() {
        job?.cancel()
        engine.stopAll()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Column {
            Text("Buzz Voice", fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text("Make the vibration motor talk", color = Muted, fontSize = 15.sp)
        }

        // Device
        Section("This phone") {
            InfoRow("Amplitude control", if (amp) "Yes" else "No", amp)
            InfoRow("Audio‑coupled haptics", if (audioHaptics) "Supported" else "Not supported", audioHaptics)
            InfoRow(
                "Motor resonance",
                if (resonant.isNaN()) "Unknown" else String.format(Locale.US, "%.0f Hz", resonant),
                null
            )
        }

        // Text
        Section("Text") {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                shape = RoundedCornerShape(16.dp)
            )
        }

        // Method
        Section("Method") {
            ChipRow(Mode.entries, mode, { it.label }) { mode = it }
            if (mode == Mode.MOTOR) {
                Spacer(Modifier.height(4.dp))
                ChipRow(MotorStyle.entries, style, { it.label }) { style = it }
                Text(style.hint, color = Muted, fontSize = 13.sp)
                LabeledSlider("Top frequency", maxHz, 100f..500f, { "${it.toInt()} Hz" }) { maxHz = it }
            } else {
                Text(
                    if (audioHaptics) "Android turns the speech audio into a motor signal. Lower the speaker to hear only the motor."
                    else "Your phone reported no audio‑coupled haptics, so this method will probably fail. Try it anyway.",
                    color = Muted, fontSize = 13.sp
                )
                LabeledSlider("Speaker volume", speakerVol, 0f..1f, { "${(it * 100).toInt()}%" }) { speakerVol = it }
            }
            LabeledSlider("Strength", gain, 0.3f..3f, { String.format(Locale.US, "%.1f×", it) }) { gain = it }
        }

        // Voice
        Section("Voice") {
            LabeledSlider("Speed", rate, 0.4f..1.5f, { String.format(Locale.US, "%.2f×", it) }) { rate = it }
            LabeledSlider("Pitch", pitch, 0.5f..2f, { String.format(Locale.US, "%.2f×", it) }) { pitch = it }
        }

        // Actions
        Button(
            onClick = {
                launchTask("Making speech…") {
                    val file = engine.synthesize(text, rate, pitch)
                    if (mode == Mode.MOTOR) {
                        status = "Analysing…"
                        val wave = withContext(Dispatchers.Default) {
                            MotorSynth.fromSpeech(WavIO.read(file), style, gain, maxHz)
                        }
                        status = String.format(Locale.US, "Speaking through motor · %.1fs", wave.durationMs / 1000f)
                        engine.playMotor(wave)
                    } else {
                        status = "Speaking through audio‑haptics"
                        engine.playAudio(file, speakerVol, withHaptics = true)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(18.dp)
        ) { Text("Speak with vibration", fontSize = 16.sp, fontWeight = FontWeight.Medium) }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    launchTask("Sweeping 40 → 500 Hz") {
                        if (mode == Mode.MOTOR) {
                            engine.playMotor(MotorSynth.sweep(40f, maxHz, 4f, gain))
                        } else {
                            val f = engine.writeTemp("sweep.wav", MotorSynth.audioSweep(40f, 1500f, 4f))
                            engine.playAudio(f, speakerVol, withHaptics = true)
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) { Text("Test tone") }
            OutlinedButton(
                onClick = {
                    launchTask("Playing on speaker") {
                        engine.playAudio(engine.synthesize(text, rate, pitch), 1f, withHaptics = false)
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) { Text("Speaker") }
            OutlinedButton(
                onClick = { stop() },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) { Text("Stop") }
        }

        // Status
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(status, color = Muted, fontSize = 14.sp)
        }

        // Tips
        Section("Tips for louder sound") {
            Tip("Lay the phone face‑down on a hard table or an empty box. The surface acts like the MacBook's trackpad glass.")
            Tip("Settings › Sounds and vibration › Vibration intensity: push every slider to max, especially Media.")
            Tip("Put your ear close to the phone in a quiet room. It's faint by nature.")
            Tip("Use 'Speaker' to hear the original voice, then compare.")
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ---------- Components ----------

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Surface(color = Card, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title.uppercase(), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp)
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, ok: Boolean?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp)
        Text(
            value,
            color = when (ok) { true -> Good; false -> Bad; null -> Muted },
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun <T> ChipRow(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            FilterChip(
                selected = item == selected,
                onClick = { onSelect(item) },
                label = { Text(label(item)) },
                shape = RoundedCornerShape(12.dp)
            )
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp)
            Text(format(value), color = Muted, fontSize = 15.sp)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun Tip(text: String) {
    Row {
        Text("•  ", color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
        Text(text, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), fontSize = 14.sp)
    }
}
