package com.exo.musicplayer.playback

import android.content.Context
import com.exo.musicplayer.compat.AudioDeviceConnectAction
import com.exo.musicplayer.compat.AudioDeviceDisconnectAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What to do when something else briefly wants the speaker. */
enum class InterruptionBehavior(val label: String, val description: String) {
    DUCK(
        "Turn down",
        "Drop the volume while a notification or other audio plays, then come back up."
    ),
    PAUSE(
        "Pause",
        "Fade out and pause completely, then resume when the other audio finishes."
    );

    companion object {
        fun fromName(name: String?): InterruptionBehavior =
            entries.firstOrNull { it.name == name } ?: DUCK
    }
}

data class InterruptionState(
    val behavior: InterruptionBehavior = InterruptionBehavior.DUCK,
    /** Allow starting playback while a call is already in progress, quietly. */
    val playDuringCalls: Boolean = true,
    /** Volume used while ducked, 0..1. */
    val duckVolume: Float = 0.25f,
    val deviceConnect: AudioDeviceConnectAction = AudioDeviceConnectAction.SWITCH_ONLY,
    val deviceDisconnect: AudioDeviceDisconnectAction = AudioDeviceDisconnectAction.PAUSE
)

class InterruptionSettings(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences("interruption", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        InterruptionState(
            behavior = InterruptionBehavior.fromName(prefs.getString(KEY_BEHAVIOR, null)),
            playDuringCalls = prefs.getBoolean(KEY_IN_CALL, true),
            duckVolume = prefs.getFloat(KEY_DUCK_VOLUME, 0.25f),
            deviceConnect = AudioDeviceConnectAction.fromName(
                prefs.getString(KEY_DEVICE_CONNECT, null) ?: prefs.getString(KEY_BT_CONNECT, null)
            ),
            deviceDisconnect = AudioDeviceDisconnectAction.fromName(
                prefs.getString(KEY_DEVICE_DISCONNECT, null) ?: prefs.getString(KEY_BT_DISCONNECT, null)
            )
        )
    )
    val state: StateFlow<InterruptionState> = _state.asStateFlow()

    fun setBehavior(behavior: InterruptionBehavior) = update {
        it.copy(behavior = behavior)
    }

    fun setPlayDuringCalls(enabled: Boolean) = update { it.copy(playDuringCalls = enabled) }

    fun setDuckVolume(value: Float) = update { it.copy(duckVolume = value.coerceIn(0.05f, 1f)) }

    fun setDeviceConnect(action: AudioDeviceConnectAction) = update { it.copy(deviceConnect = action) }

    fun setDeviceDisconnect(action: AudioDeviceDisconnectAction) = update { it.copy(deviceDisconnect = action) }

    private inline fun update(transform: (InterruptionState) -> InterruptionState) {
        val next = transform(_state.value)
        _state.value = next
        prefs.edit()
            .putString(KEY_BEHAVIOR, next.behavior.name)
            .putBoolean(KEY_IN_CALL, next.playDuringCalls)
            .putFloat(KEY_DUCK_VOLUME, next.duckVolume)
            .putString(KEY_DEVICE_CONNECT, next.deviceConnect.name)
            .putString(KEY_DEVICE_DISCONNECT, next.deviceDisconnect.name)
            .apply()
    }

    private companion object {
        const val KEY_BEHAVIOR = "behavior"
        const val KEY_IN_CALL = "play_during_calls"
        const val KEY_DUCK_VOLUME = "duck_volume"
        const val KEY_BT_CONNECT = "bluetooth_connect"
        const val KEY_BT_DISCONNECT = "bluetooth_disconnect"
        const val KEY_DEVICE_CONNECT = "audio_device_connect"
        const val KEY_DEVICE_DISCONNECT = "audio_device_disconnect"
    }
}
