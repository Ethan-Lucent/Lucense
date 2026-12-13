package com.exo.musicplayer.desktop.system

import com.exo.musicplayer.desktop.data.AppDirs
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * User-selectable Skiko graphics backend on Windows.
 *
 * Skiko's default Direct3D 12 redrawer (`DIRECT3D`) can fail with a native
 * `EXCEPTION_ACCESS_VIOLATION` inside `Direct3DRedrawer.makeDirectXSurface`
 * after `DXGI_ERROR_DEVICE_REMOVED` on some Windows 11 Intel UHD drivers
 * (including hybrid Intel + NVIDIA Optimus laptops where desktop apps run on
 * the iGPU). [AUTO] selects `OPENGL` proactively on affected adapters and
 * automatically steps down (`DIRECT3D` -> `OPENGL` -> `SOFTWARE_FAST`) if a
 * previous launch died abnormally before clean shutdown.
 */
enum class GraphicsRendererMode(val label: String, val skikoValue: String?) {
    AUTO("Auto", null),
    OPENGL("OpenGL", "OPENGL"),
    DIRECT3D("Direct3D", "DIRECT3D"),
    SOFTWARE("Software", "SOFTWARE_FAST");

    companion object {
        fun fromName(name: String?): GraphicsRendererMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: AUTO
    }
}

data class GraphicsDecision(
    val api: String,
    val mode: GraphicsRendererMode,
    val autoRecovered: Boolean,
    val proactiveOpenGl: Boolean,
    val note: String
)

object WindowsGraphicsGuard {

    private const val CONF_FILE = "graphics.conf"
    private const val LOCK_FILE = "render-session.lock"
    private const val API_DIRECT3D = "DIRECT3D"
    private const val API_OPENGL = "OPENGL"
    private const val API_SOFTWARE = "SOFTWARE_FAST"
    private const val DISPLAY_CLASS_KEY =
        "SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}"

    private val hookInstalled = AtomicBoolean(false)

    @Volatile
    var activeDecision: GraphicsDecision? = null
        internal set

    fun prepare(
        appRoot: File = AppDirs.root,
        isWindows: Boolean = Platform.isWindows,
        explicitProp: String? = System.getProperty("skiko.renderApi"),
        gpuNamesProvider: () -> List<String> = ::readWindowsGpuAdapters,
        isPidAlive: (Long) -> Boolean = ::isProcessAlive,
        applyProperty: (String) -> Unit = { System.setProperty("skiko.renderApi", it) },
        installShutdownHook: Boolean = true
    ): GraphicsDecision? {
        if (!isWindows) {
            activeDecision = null
            return null
        }

        val conf = readConf(File(appRoot, CONF_FILE))
        val mode = GraphicsRendererMode.fromName(conf["mode"])

        if (!explicitProp.isNullOrBlank()) {
            val clean = explicitProp.trim()
            writeSessionLock(appRoot, clean)
            if (installShutdownHook) registerShutdownHook(appRoot)
            val decision = GraphicsDecision(
                api = clean,
                mode = mode,
                autoRecovered = false,
                proactiveOpenGl = false,
                note = "$clean (JVM property override)"
            )
            activeDecision = decision
            return decision
        }

        var fallback = conf["fallback"]?.takeIf { it.isNotBlank() }
        var reason = conf["reason"]?.takeIf { it.isNotBlank() }
        var autoRecovered = false

        val lockFile = File(appRoot, LOCK_FILE)
        if (lockFile.isFile) {
            val lock = readSessionLock(lockFile)
            val currentPid = ProcessHandle.current().pid()
            if (lock != null && lock.second > 0L && lock.second != currentPid && !isPidAlive(lock.second)) {
                val stepped = stepDownApi(lock.first)
                fallback = stepped
                reason = "Previous session ended unexpectedly on ${lock.first}; switched to $stepped"
                autoRecovered = true
                writeConf(File(appRoot, CONF_FILE), mode, fallback, reason)
            }
        }

        var proactiveOpenGl = false
        val chosenApi = when {
            autoRecovered && fallback != null -> fallback
            mode != GraphicsRendererMode.AUTO -> mode.skikoValue!!
            fallback != null -> fallback
            shouldPreferOpenGlForGpus(runCatching { gpuNamesProvider() }.getOrDefault(emptyList())) -> {
                proactiveOpenGl = true
                API_OPENGL
            }
            else -> API_DIRECT3D
        }

        applyProperty(chosenApi)
        writeSessionLock(appRoot, chosenApi)
        if (installShutdownHook) registerShutdownHook(appRoot)

        val note = when {
            autoRecovered && reason != null -> reason
            proactiveOpenGl -> "OpenGL (Auto — Intel UHD stability mode)"
            mode != GraphicsRendererMode.AUTO -> "${mode.label} (user setting)"
            fallback != null && reason != null -> "$chosenApi ($reason)"
            fallback != null -> "$chosenApi (auto-recovered)"
            else -> "Direct3D (Auto)"
        }
        val decision = GraphicsDecision(
            api = chosenApi,
            mode = mode,
            autoRecovered = autoRecovered,
            proactiveOpenGl = proactiveOpenGl,
            note = note
        )
        activeDecision = decision
        return decision
    }

    fun saveUserMode(mode: GraphicsRendererMode, appRoot: File = AppDirs.root) {
        writeConf(File(appRoot, CONF_FILE), mode = mode, fallback = null, reason = null)
    }

    fun markCleanExit(appRoot: File = AppDirs.root) {
        runCatching { File(appRoot, LOCK_FILE).delete() }
    }

    internal fun shouldPreferOpenGlForGpus(gpuNames: List<String>): Boolean =
        gpuNames.any { raw ->
            val name = raw.lowercase()
            "intel" in name && (
                "uhd graphics" in name ||
                    "hd graphics" in name ||
                    "iris(r) plus" in name ||
                    "iris plus" in name ||
                    "iris(r) pro" in name ||
                    "iris pro" in name
                )
        }

    internal fun stepDownApi(failedApi: String): String = when (failedApi.uppercase()) {
        API_DIRECT3D -> API_OPENGL
        API_OPENGL -> API_SOFTWARE
        else -> API_SOFTWARE
    }

    private fun readWindowsGpuAdapters(): List<String> = runCatching {
        if (!Platform.isWindows) return@runCatching emptyList()
        val found = mutableListOf<String>()
        for (i in 0..9) {
            val subKey = "$DISPLAY_CLASS_KEY\\${i.toString().padStart(4, '0')}"
            if (!Advapi32Util.registryKeyExists(WinReg.HKEY_LOCAL_MACHINE, subKey)) continue
            if (Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, subKey, "DriverDesc")) {
                val desc = Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, subKey, "DriverDesc")
                if (!desc.isNullOrBlank()) found += desc.trim()
            }
        }
        found
    }.getOrDefault(emptyList())

    private fun isProcessAlive(pid: Long): Boolean =
        runCatching { ProcessHandle.of(pid).map { it.isAlive }.orElse(false) }.getOrDefault(false)

    private fun registerShutdownHook(appRoot: File) {
        if (!hookInstalled.compareAndSet(false, true)) return
        runCatching {
            Runtime.getRuntime().addShutdownHook(Thread({ markCleanExit(appRoot) }, "lucense-gfx-lock-cleanup"))
        }
    }

    private fun writeSessionLock(appRoot: File, api: String) {
        runCatching {
            appRoot.mkdirs()
            val pid = ProcessHandle.current().pid()
            File(appRoot, LOCK_FILE).writeText("$api\t$pid\t${System.currentTimeMillis()}\n", Charsets.UTF_8)
        }
    }

    private fun readSessionLock(file: File): Pair<String, Long>? = runCatching {
        val parts = file.readText(Charsets.UTF_8).trim().split('\t')
        val api = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@runCatching null
        val pid = parts.getOrNull(1)?.toLongOrNull() ?: return@runCatching null
        api to pid
    }.getOrNull()

    private fun readConf(file: File): Map<String, String> = runCatching {
        if (!file.isFile) return@runCatching emptyMap()
        buildMap {
            for (line in file.readLines(Charsets.UTF_8)) {
                val eq = line.indexOf('=')
                if (eq > 0) {
                    put(line.substring(0, eq).trim(), line.substring(eq + 1).trim())
                }
            }
        }
    }.getOrDefault(emptyMap())

    private fun writeConf(file: File, mode: GraphicsRendererMode, fallback: String?, reason: String?) {
        runCatching {
            file.parentFile?.mkdirs()
            val text = buildString {
                appendLine("mode=${mode.name}")
                if (!fallback.isNullOrBlank()) appendLine("fallback=$fallback")
                if (!reason.isNullOrBlank()) appendLine("reason=${reason.replace('\n', ' ')}")
            }
            file.writeText(text, Charsets.UTF_8)
        }
    }
}
