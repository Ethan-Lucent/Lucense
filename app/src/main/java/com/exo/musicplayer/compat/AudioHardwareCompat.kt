package com.exo.musicplayer.compat

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.exo.musicplayer.playback.AudioFxState
import com.exo.musicplayer.playback.AudioOutputRepository

/**
 * Inspects Android audio hardware endpoints (speakers, wired headphones,
 * Bluetooth A2DP / LE Audio, USB DACs, HDMI) and builds honest live
 * [AudioFormatStatus] reports for diagnostics.
 */
class AudioHardwareCompat(
    context: Context,
    private val outputRepository: AudioOutputRepository
) : IAudioDeviceManager {

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    override fun listDevices(): List<CompatAudioDevice> =
        rawOutputDevices().map { it.toCompatDevice() }

    override fun activeDevice(): CompatAudioDevice? {
        val selected = outputRepository.selectedDevices().firstOrNull()
        if (selected != null) return selected.toCompatDevice()
        // When Android handles routing automatically, external sinks take priority over the speaker.
        val all = rawOutputDevices()
        val preferred = all.firstOrNull { isExternalSink(it.type) } ?: all.firstOrNull()
        return preferred?.toCompatDevice()
    }

    fun hasUsbDac(): Boolean = rawOutputDevices().any {
        it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
    }

    fun preferredBackend(): AudioBackendKind =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) AudioBackendKind.AAUDIO
        else AudioBackendKind.AUDIO_TRACK

    fun nativeOutputSampleRateHz(): Int =
        audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48_000

    fun formatStatus(fx: AudioFxState, levellingOn: Boolean): AudioFormatStatus {
        val active = activeDevice()
        val rate = active?.sampleRatesHz?.maxOrNull()?.coerceAtMost(192_000)
            ?: nativeOutputSampleRateHz()
        val dspActive = fx.speed !in 0.999f..1.001f ||
            kotlin.math.abs(fx.pitchSemitones) >= 0.05f ||
            fx.reverbEnabled ||
            fx.eqEnabled ||
            fx.drive > 0.01f ||
            fx.lofi > 0.01f ||
            fx.tremolo > 0.01f ||
            fx.rotate > 0.01f ||
            fx.echo > 0.01f ||
            levellingOn
        return AudioFormatStatus(
            sourceSampleRateHz = 0,
            outputSampleRateHz = rate,
            bitDepth = 16,
            channels = 2,
            backend = preferredBackend(),
            // Android's AudioTrack/Media3 path goes through AudioFlinger (shared mixer),
            // never claiming bit-perfect exclusive USB transfer.
            exclusive = false,
            dspBypass = !dspActive,
            unityVolume = !levellingOn
        )
    }

    private fun rawOutputDevices(): List<AudioDeviceInfo> =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in OUTPUT_TYPES }

    private fun AudioDeviceInfo.toCompatDevice(): CompatAudioDevice {
        val kind = classifyType(type)
        val label = productName?.toString()?.trim().orEmpty().ifBlank { kind.label }
        return CompatAudioDevice(
            id = "$type|$label",
            name = if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) "Phone speaker" else label,
            kind = kind,
            sampleRatesHz = sampleRates.toList().sorted(),
            channelCounts = channelCounts.toList().sorted(),
            isDefault = type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        )
    }

    private fun classifyType(type: Int): AudioDeviceKind = when {
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioDeviceKind.SPEAKER
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> AudioDeviceKind.WIRED_HEADPHONES
        type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> AudioDeviceKind.WIRED_HEADSET
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> AudioDeviceKind.BLUETOOTH_A2DP
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) ->
            AudioDeviceKind.BLUETOOTH_LE
        type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_ACCESSORY -> AudioDeviceKind.USB_DAC
        type == AudioDeviceInfo.TYPE_HDMI || type == AudioDeviceInfo.TYPE_HDMI_ARC -> AudioDeviceKind.HDMI
        type == AudioDeviceInfo.TYPE_DOCK -> AudioDeviceKind.DOCK
        type == AudioDeviceInfo.TYPE_HEARING_AID -> AudioDeviceKind.HEARING_AID
        else -> AudioDeviceKind.UNKNOWN
    }

    private fun isExternalSink(type: Int): Boolean =
        type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER && type in OUTPUT_TYPES

    private companion object {
        val OUTPUT_TYPES = buildSet {
            add(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_USB_DEVICE)
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
            add(AudioDeviceInfo.TYPE_USB_ACCESSORY)
            add(AudioDeviceInfo.TYPE_HDMI)
            add(AudioDeviceInfo.TYPE_HDMI_ARC)
            add(AudioDeviceInfo.TYPE_DOCK)
            add(AudioDeviceInfo.TYPE_HEARING_AID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }
    }
}
