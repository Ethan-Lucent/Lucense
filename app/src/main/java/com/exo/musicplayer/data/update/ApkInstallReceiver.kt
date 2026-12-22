package com.exo.musicplayer.data.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/**
 * Receives commit results from [PackageInstaller.Session] and forwards user confirmation
 * prompts or detailed failure codes back to [AndroidAppUpdater.installEvents].
 */
class ApkInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val rawMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }.onFailure { err ->
                        AndroidAppUpdater.emitInstallEvent(
                            AndroidAppUpdater.InstallSessionEvent.Failed(
                                status = PackageInstaller.STATUS_FAILURE,
                                message = err.message ?: "Couldn't open Android install confirmation."
                            )
                        )
                    }
                } else {
                    AndroidAppUpdater.emitInstallEvent(
                        AndroidAppUpdater.InstallSessionEvent.Failed(
                            status = PackageInstaller.STATUS_FAILURE,
                            message = "Android did not return an install confirmation screen."
                        )
                    )
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                AndroidAppUpdater.emitInstallEvent(AndroidAppUpdater.InstallSessionEvent.Success)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                AndroidAppUpdater.emitInstallEvent(AndroidAppUpdater.InstallSessionEvent.Aborted)
            }
            else -> {
                AndroidAppUpdater.emitInstallEvent(
                    AndroidAppUpdater.InstallSessionEvent.Failed(
                        status = status,
                        message = describeFailure(status, rawMessage)
                    )
                )
            }
        }
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "com.exo.musicplayer.action.APK_INSTALL_STATUS"

        private fun describeFailure(status: Int, rawMessage: String): String {
            val base = when (status) {
                PackageInstaller.STATUS_FAILURE_INVALID ->
                    "Downloaded APK was rejected as invalid by Android. Try downloading again."
                PackageInstaller.STATUS_FAILURE_CONFLICT ->
                    "Update conflicts with the installed app signature or version."
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                    "This APK is not compatible with your device CPU or Android version."
                PackageInstaller.STATUS_FAILURE_STORAGE ->
                    "Not enough free storage space to install the update."
                PackageInstaller.STATUS_FAILURE_BLOCKED ->
                    "Installation was blocked by Android or Play Protect."
                else -> "Android package installer failed."
            }
            return if (rawMessage.isNotBlank()) "$base ($rawMessage)" else base
        }
    }
}
