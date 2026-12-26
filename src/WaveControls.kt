package rs.mediacore.alpha

import android.content.*
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlin.math.*

fun WaveMode.title() = when (this) {
    WaveMode.DYNAMIC -> "Dynamic Wave"
    WaveMode.SPECTRUM -> "Spectrum"
    WaveMode.MIRROR -> "Mirror"
    WaveMode.STATIC -> label("Statični talas", "Static wave")
}

fun chooseWave(mode: WaveMode) {
    Hub.waveMode = mode
    Hub.prefs.edit().putString("waveMode", mode.name).apply()
}

/** Only subscribe while the player or its controls are on screen. */
@Composable fun Main.wavePower(): Pair<Boolean, Boolean> {
    val manager = remember { getSystemService(PowerManager::class.java) }
    var saving by remember { mutableStateOf(manager.isPowerSaveMode) }
    var awake by remember { mutableStateOf(manager.isInteractive) }
    DisposableEffect(screenVisible) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                saving = manager.isPowerSaveMode
                awake = manager.isInteractive
            }
        }
        if (screenVisible) {
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            ContextCompat.registerReceiver(this@wavePower, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiver.onReceive(null, null)
        }
        val registered = screenVisible
        onDispose { if (registered) unregisterReceiver(receiver) }
    }
    return saving to (screenVisible && awake)
}

@Composable fun WaveOptions() {
    val current = Hub.waveMode
    val preview = remember { floatArrayOf(.28f,.44f,.65f,.97f,.53f,.33f,.68f,.81f,.91f,.52f,.36f,.48f,.74f,.53f,.34f,.18f) }
    Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WaveMode.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { mode ->
                    val active = mode == current
                    val ink = if (active) accent else muted
                    val shape = RoundedCornerShape(16.dp)
                    Column(Modifier.weight(1f).clip(shape)
                        .background(if (active) ink.copy(.12f) else MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(1.dp, if (active) ink else Color.Transparent, shape)
                        .semantics { selected = active }
                        .clickable(role = Role.RadioButton) { chooseWave(mode) }
                        .padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
                            val step = size.width / preview.size
                            for (i in preview.indices) {
                                val a = preview[i]
                                val value = when (mode) {
                                    WaveMode.DYNAMIC -> a * (.5f + .5f * sin(i * .56f + .5f).let { abs(it) })
                                    WaveMode.MIRROR -> preview[abs(2 * i - preview.lastIndex)]
                                    else -> a
                                }
                                val x = (i + .5f) * step
                                val bottom = if (mode == WaveMode.SPECTRUM) size.height else center.y * (1 + value)
                                drawLine(if (i < 9) ink else ink.copy(.5f), Offset(x, bottom), Offset(x, bottom - value * size.height), step * .51f, StrokeCap.Round)
                            }
                        }
                        Text(mode.title(), color = ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
    if (current != WaveMode.STATIC) {
        Chips {
            listOf(30, 60).forEach { fps ->
                Chip("$fps FPS", Hub.waveFps == fps) {
                    Hub.waveFps = fps
                    Hub.prefs.edit().putInt("waveFps", fps).apply()
                }
            }
        }
        Hint(label("30 FPS troši manje energije. Štednja baterije automatski uključuje statični talas.",
            "30 FPS uses less power. Battery Saver switches to the static wave automatically."), Modifier.padding(20.dp, 6.dp))
    }
}

@Composable fun WaveSwitch(saving: Boolean) {
    Row(Modifier.clip(CircleShape).background(Color.White.copy(.08f))
        .clickable(enabled = !saving, role = Role.Button, onClickLabel = label("Promeni talas", "Switch waveform")) { chooseWave(Hub.waveMode.next()) }
        .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Equalizer, null, tint = accent, modifier = Modifier.size(16.dp))
        Text(if (saving) label("Štednja", "Saver") else Hub.waveMode.title(), style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

private class Pulse {
    val bands = FloatArray(Spectrum.BANDS)
    var tick by mutableIntStateOf(0)
    var blend = 0f
    var bass = 0f
    var strength = 0f

    fun update(levels: FloatArray?, dt: Float) {
        var low = 0f
        var strongest = 0f
        for (i in bands.indices) {
            // Give narrow tones a small shoulder without shifting their center frequency.
            var target = levels?.get(i) ?: 0f
            if (levels != null) {
                if (i > 0) target = max(target, levels[i - 1] * .6f)
                if (i < bands.lastIndex) target = max(target, levels[i + 1] * .6f)
            }
            val tau = if (target > bands[i]) .026f else .13f
            bands[i] += (target - bands[i]) * (1 - exp(-dt / tau))
            if (i < 5) low = max(low, bands[i])
            strongest = max(strongest, bands[i])
        }
        bass = low
        strength = strongest
        blend = (blend + if (levels == null) -dt * 4f else dt * 7f).coerceIn(0f, 1f)
        tick++
    }
}

@Composable fun Main.WaveTrack(bars: FloatArray, at: Float, live: Boolean, mode: WaveMode, shown: Boolean) {
    val lime = accent
    val c = controller
    val fps = Hub.waveFps
    val animated = shown && mode != WaveMode.STATIC
    val playing = Now.playing
    val pulse = remember(Now.id, animated) { Pulse() }
    LaunchedEffect(pulse, playing, c, fps, live) {
        if (!animated || c == null) return@LaunchedEffect
        if (!playing) {
            while (pulse.blend > 0f) { delay(32); pulse.update(null, .032f) }
            return@LaunchedEffect
        }
        val window = PcmWindow()
        val fft = Spectrum()
        PcmWindow.listening.set(window)
        try {
            val interval = 1_000_000_000L / fps
            var last = SystemClock.elapsedRealtimeNanos() - interval
            while (isActive && c.isConnected) {
                val now = SystemClock.elapsedRealtimeNanos()
                val position = c.currentPosition
                val valid = withContext(Dispatchers.Default) {
                    val hz = window.read(position, live, fft.input)
                    if (hz != 0) fft.analyze(hz)
                    hz != 0
                }
                if (valid || pulse.blend > 0) pulse.update(if (valid) fft.levels else null, ((now - last) / 1e9f).coerceIn(.001f, .1f))
                last = now
                val remaining = interval - (SystemClock.elapsedRealtimeNanos() - now)
                delay(max(1L, (remaining + 999999) / 1000000))
            }
        } finally {
            PcmWindow.listening.compareAndSet(window, null)
        }
    }
    Canvas(Modifier.fillMaxWidth().height(44.dp)) {
        // Observe only from the draw pass: no recomposition or layout per animation frame.
        pulse.tick
        drawWave(bars, pulse, at, live, mode, lime, SongBuffer.fraction(Now.position, Now.buffered, Now.duration))
    }
}

private fun DrawScope.drawWave(bars: FloatArray, pulse: Pulse, at: Float, live: Boolean, mode: WaveMode, lime: Color, buffered: Float) {
    val blend = pulse.blend
    val bands = pulse.bands
    val upright = mode == WaveMode.SPECTRUM
    val count = if (upright && blend > 0f) bands.size else bars.size
    val step = size.width / count
    val width = step * (if (upright) .65f else .56f)
    val room = (size.height - width) / 2
    val base = center.y + if (upright) room * blend else 0f
    for (i in 0 until count) {
        val x = step * (i + .5f)
        val stored = bars[i * bars.size / count]
        val shape = stored.coerceAtLeast(.035f)
        val height = when (mode) {
            WaveMode.STATIC -> shape
            WaveMode.DYNAMIC -> {
                val band = bands[i / 2]
                val energy = band * band
                val movement = shape * (.28f + .32f * pulse.bass + .23f * pulse.strength) + .54f * energy
                shape + (movement - shape) * blend
            }
            WaveMode.SPECTRUM -> shape + (bands[i.coerceAtMost(bands.lastIndex)] - shape) * blend
            WaveMode.MIRROR -> {
                val index = if (i < bands.size) bands.lastIndex - i else i - bands.size
                shape + (bands[index] - shape) * blend
            }
        }.coerceIn(.035f, 1f)
        val played = live || x <= at * size.width
        val ink = when {
            played && (!live || stored >= 0f || blend > 0f) -> lime
            x <= buffered * size.width -> Color.White.copy(.68f)
            buffered > 0f || (stored < 0f && blend == 0f) -> Color.White.copy(.19f)
            else -> Color.White.copy(.4f)
        }
        val y = room * height
        val bottom = base + y * (if (upright) 1 - blend else 1f)
        drawLine(ink, Offset(x, bottom - 2 * y), Offset(x, bottom), width, StrokeCap.Round)
    }
}
