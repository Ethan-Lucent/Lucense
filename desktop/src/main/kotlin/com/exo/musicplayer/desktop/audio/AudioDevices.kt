package com.exo.musicplayer.desktop.audio

import com.exo.musicplayer.desktop.system.Platform
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.Mixer
import javax.sound.sampled.SourceDataLine

/** A desktop audio endpoint (Java Sound mixer or Windows WASAPI device). */
data class DesktopAudioOutput(
    val name: String,
    val mixerInfo: Mixer.Info?,
    val wasapiDeviceId: String? = null
) {
    val isDefault: Boolean get() = mixerInfo == null && wasapiDeviceId == null
}

/**
 * Output enumeration and line opening.
 *
 * Worth contrasting with Android: there, the audio policy can silently override
 * a per-track device choice, which is why simultaneous multi-device output had
 * to ship as "experimental". On Windows each mixer is an independent endpoint
 * that can be opened directly, so playing to several devices at once is a
 * first-class capability rather than a workaround.
 */
object AudioDevices {

    /** Everything is decoded to this before it reaches a device. */
    val FORMAT: AudioFormat = AudioFormat(
        AudioFormat.Encoding.PCM_SIGNED,
        44100f, 16, 2, 4, 44100f, false
    )

    fun outputs(): List<DesktopAudioOutput> {
        if (Platform.isWindows && WindowsWasapi.isAvailable()) {
            val found = WindowsWasapi.listDevices()
                .distinctBy { it.name }
                .map { DesktopAudioOutput(name = it.name, mixerInfo = null, wasapiDeviceId = it.id) }
            return listOf(DesktopAudioOutput("System default", null, null)) + found
        }
        val found = AudioSystem.getMixerInfo().mapNotNull { info ->
            val mixer = runCatching { AudioSystem.getMixer(info) }.getOrNull()
                ?: return@mapNotNull null
            val canPlay = mixer.sourceLineInfo.any { lineInfo ->
                lineInfo is DataLine.Info &&
                    SourceDataLine::class.java.isAssignableFrom(lineInfo.lineClass)
            }
            if (!canPlay) return@mapNotNull null
            DesktopAudioOutput(info.name.trim().ifBlank { info.description }, info)
        }.distinctBy { it.name }

        return listOf(DesktopAudioOutput("System default", null)) + found
    }

    /** 16-bit stereo at [rate], the shape everything is written to a device in. */
    fun format(rate: Int): AudioFormat =
        AudioFormat(AudioFormat.Encoding.PCM_SIGNED, rate.toFloat(), 16, 2, 4, rate.toFloat(), false)

    /**
     * The rate playback runs at, chosen once when the engine starts.
     *
     * Everything used to be 44.1 kHz. A desktop's sound server runs at a rate of
     * its own - PipeWire at 48 kHz unless told otherwise - and converts whatever
     * it is handed to that, so a 48 kHz song was converted twice (to 44.1 here,
     * back to 48 there) and a 44.1 kHz one once by the server. Played at the
     * server's own rate, the server converts nothing, and the one conversion
     * left is Lucense's, with its 64-tap filter.
     *
     * [preferred] (Settings, 0 for automatic) or -Dlucense.audio.rate wins;
     * automatic on Linux asks pactl for the sound server's rate, elsewhere it
     * stays 44.1 kHz until measured there. Whatever is chosen is tried on the
     * default device first, and 44.1 kHz is what's left if that fails.
     */
    /**
     * Non-blocking rate selection for instant startup on the UI thread.
     *
     * Avoids spawning `pactl info` or opening a blocking ALSA/PipeWire probe line
     * before the window appears (which stalled relaunches while PipeWire was still
     * tearing down the previous instance's stream). Uses the explicit property,
     * user preference, or last cached server rate, falling back to 48 kHz on Linux
     * and 44.1 kHz elsewhere.
     */
    fun playbackRateFast(preferred: Int = 0, cachedServerRate: Int = 0): Int {
        val asked = System.getProperty("lucense.audio.rate")?.trim()?.toIntOrNull()?.takeIf { it in RATES }
            ?: preferred.takeIf { it in RATES }
            ?: cachedServerRate.takeIf { it in RATES }
        return asked ?: if (Platform.isLinux || Platform.isWindows) 48_000 else 44_100
    }

    fun playbackRate(preferred: Int = 0): Int {
        val asked = System.getProperty("lucense.audio.rate")?.trim()?.toIntOrNull()?.takeIf { it in RATES }
            ?: preferred.takeIf { it in RATES }
        val chosen = asked ?: when {
            Platform.isLinux -> detectServerRate() ?: 48_000
            Platform.isWindows -> WindowsWasapi.defaultSampleRate()?.takeIf { it in RATES } ?: 48_000
            else -> 44_100
        }
        val usable = chosen == 44_100 || openOutput(null, format(chosen))?.let { it.close(); true } == true
        val rate = if (usable) chosen else 44_100
        System.err.println("Lucense: audio at $rate Hz" + if (rate != chosen) " ($chosen Hz couldn't be opened)" else "")
        return rate
    }

    /** The sound server's own rate, from pactl's default sample specification; null when there is no saying. */
    fun detectServerRate(): Int? = runCatching {
        val process = ProcessBuilder("pactl", "info").redirectErrorStream(true).start()
        val finished = process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return null
        }
        val text = process.inputStream.bufferedReader().readText()
        Regex("Default Sample Specification:.*?(\\d+)Hz").find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in RATES }
    }.getOrNull()

    /** Rates playback will run at. */
    val RATES = setOf(44_100, 48_000, 88_200, 96_000)

    /**
     * Opens [output] as an [AudioOutput], preferring Windows WASAPI Shared-Mode when
     * available and falling back to Java Sound [SourceDataLine] elsewhere.
     */
    fun openOutput(output: DesktopAudioOutput?, format: AudioFormat = FORMAT): AudioOutput? {
        if (Platform.isWindows && WindowsWasapi.isAvailable()) {
            val targetId = if (output == null || output.isDefault) null else output.wasapiDeviceId ?: output.name
            val direct = WindowsWasapi.open(targetId, format)
            if (direct != null) return direct
            if (output != null && !output.isDefault) {
                val refreshed = WindowsWasapi.listDevices().firstOrNull { it.name == output.name }
                if (refreshed != null && refreshed.id != targetId) {
                    WindowsWasapi.open(refreshed.id, format)?.let { return it }
                }
            }
        }
        return openLine(output, format)?.let(::JavaSoundAudioOutput)
    }

    fun openLine(output: DesktopAudioOutput?, format: AudioFormat = FORMAT): SourceDataLine? {
        val primary = openLineOnce(output?.mixerInfo, format)
        if (primary != null || output?.mixerInfo == null) return primary
        // A USB/wireless endpoint reconnecting can leave a stale Mixer.Info reference;
        // re-query Java Sound by output name once before giving up.
        val refreshed = AudioSystem.getMixerInfo().firstOrNull { info ->
            val label = info.name.trim().ifBlank { info.description }
            label == output.name && AudioSystem.getMixer(info).sourceLineInfo.any { lineInfo ->
                lineInfo is DataLine.Info && SourceDataLine::class.java.isAssignableFrom(lineInfo.lineClass)
            }
        }
        return if (refreshed != null) openLineOnce(refreshed, format) else null
    }

    private fun openLineOnce(mixerInfo: Mixer.Info?, format: AudioFormat): SourceDataLine? = runCatching {
        val info = DataLine.Info(SourceDataLine::class.java, format)
        val line = if (mixerInfo == null) {
            AudioSystem.getLine(info) as SourceDataLine
        } else {
            AudioSystem.getMixer(mixerInfo).getLine(info) as SourceDataLine
        }
        // Generous buffer: an underrun is far more audible than added latency.
        // Windows DirectSound advances its cursor in ~46 ms quanta, so use ~278 ms (12288 frames @ 44.1k)
        // there; Linux/macOS keep ~186 ms (8192 frames @ 44.1k).
        val baseFrames = if (Platform.isWindows) 12_288L else 8_192L
        line.open(format, format.frameSize * (baseFrames * format.sampleRate.toLong() / 44_100L).toInt())
        line.start()
        line
    }.getOrNull()
}
