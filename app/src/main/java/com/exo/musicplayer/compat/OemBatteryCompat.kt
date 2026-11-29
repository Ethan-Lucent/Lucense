package com.exo.musicplayer.compat

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.exo.musicplayer.playback.BackgroundPlay

/**
 * Manufacturer-aware battery & autostart compatibility helper for Android.
 *
 * Stock Android's battery-optimization whitelist is often bypassed by OEM
 * power managers (Samsung Sleeping Apps, Xiaomi HyperOS/MIUI Autostart,
 * OnePlus OxygenOS, Oppo ColorOS, Vivo Funtouch, Huawei EMUI). This resolves
 * the safest OEM power-manager activity present on the device and always falls
 * back to Android's standard battery / app-details screens.
 */
object OemBatteryCompat {

    val oem: AndroidOem by lazy {
        OemCompatibility.detect(Build.MANUFACTURER, Build.BRAND)
    }

    /**
     * Opens the manufacturer's autostart or battery-management screen when
     * available on this device, falling back to [BackgroundPlay.ask].
     */
    fun openOemBatterySettings(context: Context) {
        val candidates = candidateComponents(oem)
        val pm = context.packageManager
        for ((pkg, cls) in candidates) {
            val intent = Intent().apply {
                component = ComponentName(pkg, cls)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val resolvable = runCatching { pm.resolveActivity(intent, 0) != null }.getOrDefault(false)
            if (resolvable && runCatching { context.startActivity(intent) }.isSuccess) {
                return
            }
        }
        BackgroundPlay.ask(context)
    }

    private fun candidateComponents(oem: AndroidOem): List<Pair<String, String>> = when (oem) {
        AndroidOem.SAMSUNG -> listOf(
            "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
            "com.samsung.android.sm_cn" to "com.samsung.android.sm.ui.ram.AutoRunActivity",
            "com.samsung.android.sm" to "com.samsung.android.sm.ui.battery.BatteryActivity"
        )
        AndroidOem.XIAOMI -> listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.miui.powerkeeper" to "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
        )
        AndroidOem.ONEPLUS -> listOf(
            "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
            "com.oplus.battery" to "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"
        )
        AndroidOem.OPPO -> listOf(
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity"
        )
        AndroidOem.VIVO -> listOf(
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
        )
        AndroidOem.HUAWEI -> listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity"
        )
        AndroidOem.GOOGLE, AndroidOem.GENERIC -> emptyList()
    }
}
