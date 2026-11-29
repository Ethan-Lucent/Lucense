package com.exo.musicplayer.compat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.core.content.ContextCompat
import com.exo.musicplayer.MusicApp
import com.exo.musicplayer.playback.BackgroundPlay

/**
 * Android implementation of [SystemCompatibilityFacade].
 *
 * Brings together OEM battery health, notification permission status,
 * AudioDeviceInfo hardware inspection (USB DAC / Bluetooth / high-res),
 * Android Auto MediaLibraryService readiness, and system theme detection.
 */
class AndroidCompatibilityFacade(
    private val app: MusicApp
) : SystemCompatibilityFacade {

    val hardware = AudioHardwareCompat(app, app.audioOutputs)

    val oem: AndroidOem get() = OemBatteryCompat.oem

    override val audioDevices: IAudioDeviceManager get() = hardware

    override val systemTheme: ISystemThemeProvider = object : ISystemThemeProvider {
        override fun systemPrefersDark(): Boolean {
            val mode = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return mode == Configuration.UI_MODE_NIGHT_YES
        }
    }

    override val capabilities: PlatformCapabilities = PlatformCapabilities(
        platform = PlatformKind.ANDROID,
        mediaSession = true,
        mediaLibraryBrowsing = true,
        backgroundPlayback = true,
        deviceHotplug = true,
        exclusiveAudio = false,
        hardwareSampleRateSwitch = false,
        desktopNotifications = true,
        systemThemeDetection = true,
        traySupport = false,
        suspendRecovery = true,
        usbDacDetection = true,
        bluetoothControls = true
    )

    fun notificationsGranted(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun openOemBatterySettings(context: Context) = OemBatteryCompat.openOemBatterySettings(context)

    override fun diagnostics(): SystemDiagnosticsReport {
        val devices = hardware.listDevices()
        val active = hardware.activeDevice()
        val format = hardware.formatStatus(
            fx = app.audioFx.state.value,
            levellingOn = app.prefs.levelling.value
        )
        val bgAllowed = BackgroundPlay.allowed(app)
        val notifOk = notificationsGranted()
        val hasUsb = hardware.hasUsbDac()

        val checks = buildList {
            add(
                HealthCheckItem(
                    name = "Background playback & battery",
                    status = when {
                        bgAllowed -> HealthStatus.OK
                        else -> HealthStatus.WARNING
                    },
                    detail = if (bgAllowed) {
                        "Unrestricted on ${oem.label} (${oem.skinName})"
                    } else {
                        "Battery optimization active (${oem.skinName}) — ${oem.guidance}"
                    }
                )
            )
            add(
                HealthCheckItem(
                    name = "Media notification permission",
                    status = if (notifOk) HealthStatus.OK else HealthStatus.WARNING,
                    detail = if (notifOk) {
                        "Granted (lock-screen and shade controls active)"
                    } else {
                        "Notification permission denied — Android 13+ hides playback controls without it"
                    }
                )
            )
            add(
                HealthCheckItem(
                    name = "Audio hardware & outputs",
                    status = if (devices.isNotEmpty()) HealthStatus.OK else HealthStatus.WARNING,
                    detail = buildString {
                        append(active?.let { "${it.name} (${it.kind.label})" } ?: "Default output")
                        append(" · ${devices.size} output${if (devices.size == 1) "" else "s"}")
                        if (hasUsb) append(" · USB DAC connected")
                        if (active?.supportsHighRes == true) append(" · High-res capable")
                    }
                )
            )
            add(
                HealthCheckItem(
                    name = "Signal chain",
                    status = HealthStatus.OK,
                    detail = format.summary()
                )
            )
            add(
                HealthCheckItem(
                    name = "System media integration",
                    status = HealthStatus.OK,
                    detail = "Media3 MediaLibrarySession (Android Auto, Bluetooth AVRCP, headset resumption)"
                )
            )
        }

        val osDetail = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val envDetail = "${Build.MANUFACTURER} ${Build.MODEL} · ${oem.skinName}"
        return SystemDiagnosticsReport(
            platform = PlatformKind.ANDROID,
            osDetail = osDetail,
            environmentDetail = envDetail.trim(),
            audioBackend = hardware.preferredBackend(),
            capabilities = capabilities,
            activeDevice = active,
            formatStatus = format,
            checks = checks
        )
    }
}
