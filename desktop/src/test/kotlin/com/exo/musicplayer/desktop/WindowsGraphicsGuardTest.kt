package com.exo.musicplayer.desktop

import com.exo.musicplayer.desktop.system.GraphicsRendererMode
import com.exo.musicplayer.desktop.system.WindowsGraphicsGuard
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsGraphicsGuardTest {

    private fun tempRoot(): File = Files.createTempDirectory("lucense-gfx-test").toFile().also { it.deleteOnExit() }

    @Test
    fun `does nothing outside Windows`() {
        val root = tempRoot()
        var applied: String? = null
        val decision = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = false,
            explicitProp = null,
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertNull(decision)
        assertNull(applied)
    }

    @Test
    fun `keeps Direct3D on non-Intel GPUs in Auto mode`() {
        val root = tempRoot()
        var applied: String? = null
        val decision = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = null,
            gpuNamesProvider = { listOf("NVIDIA GeForce RTX 4070") },
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertEquals("DIRECT3D", applied)
        assertEquals("DIRECT3D", decision?.api)
        assertFalse(decision?.proactiveOpenGl == true)
        assertFalse(decision?.autoRecovered == true)
    }

    @Test
    fun `proactively selects OpenGL on Intel UHD and hybrid Optimus systems`() {
        val root = tempRoot()
        var applied: String? = null
        val decision = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = null,
            gpuNamesProvider = { listOf("Intel(R) UHD Graphics", "NVIDIA GeForce GTX 1660 Ti") },
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertEquals("OPENGL", applied)
        assertEquals("OPENGL", decision?.api)
        assertTrue(decision?.proactiveOpenGl == true)
    }

    @Test
    fun `auto-recovers down the ladder when previous launch crashed before clean exit`() {
        val root = tempRoot()
        // Simulate a prior run on DIRECT3D that died natively without cleaning up render-session.lock.
        File(root, "render-session.lock").writeText("DIRECT3D\t999999\t1000\n")

        var applied: String? = null
        val firstRecovery = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = null,
            gpuNamesProvider = { listOf("AMD Radeon RX 7800 XT") },
            isPidAlive = { false },
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertEquals("OPENGL", applied)
        assertTrue(firstRecovery?.autoRecovered == true)

        // Simulate clean exit clearing the lock: subsequent launch keeps persisted OPENGL fallback without stepping further.
        WindowsGraphicsGuard.markCleanExit(root)
        val afterClean = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = null,
            gpuNamesProvider = { listOf("AMD Radeon RX 7800 XT") },
            isPidAlive = { false },
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertEquals("OPENGL", applied)
        assertFalse(afterClean?.autoRecovered == true)

        // Now simulate OPENGL itself crashing -> steps down to SOFTWARE_FAST.
        File(root, "render-session.lock").writeText("OPENGL\t999998\t2000\n")
        val secondRecovery = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = null,
            gpuNamesProvider = { listOf("AMD Radeon RX 7800 XT") },
            isPidAlive = { false },
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertEquals("SOFTWARE_FAST", applied)
        assertTrue(secondRecovery?.autoRecovered == true)

        // Switching user mode resets prior fallback cleanly.
        WindowsGraphicsGuard.markCleanExit(root)
        WindowsGraphicsGuard.saveUserMode(GraphicsRendererMode.DIRECT3D, root)
        val manual = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = null,
            gpuNamesProvider = { listOf("Intel(R) UHD Graphics") },
            isPidAlive = { false },
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertEquals("DIRECT3D", applied)
        assertEquals(GraphicsRendererMode.DIRECT3D, manual?.mode)

        // If the explicit DIRECT3D mode crashes, recovery steps to OPENGL and STAYS on OPENGL
        // across subsequent clean launches rather than bouncing back into a crash loop.
        File(root, "render-session.lock").writeText("DIRECT3D\t999997\t3000\n")
        val manualCrashRecovery = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = null,
            gpuNamesProvider = { listOf("NVIDIA GeForce RTX 4070") },
            isPidAlive = { false },
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertEquals("OPENGL", applied)
        assertTrue(manualCrashRecovery?.autoRecovered == true)

        WindowsGraphicsGuard.markCleanExit(root)
        val persistedManualFallback = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = null,
            gpuNamesProvider = { listOf("NVIDIA GeForce RTX 4070") },
            isPidAlive = { false },
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertEquals("OPENGL", applied)
        assertFalse(persistedManualFallback?.autoRecovered == true)
    }

    @Test
    fun `does not trigger fallback while lock PID is still alive and honours explicit JVM property`() {
        val root = tempRoot()
        File(root, "render-session.lock").writeText("DIRECT3D\t12345\t1000\n")

        var applied: String? = null
        val decision = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = null,
            gpuNamesProvider = { listOf("NVIDIA GeForce RTX 3060") },
            isPidAlive = { true },
            applyProperty = { applied = it },
            installShutdownHook = false
        )
        assertEquals("DIRECT3D", applied)
        assertFalse(decision?.autoRecovered == true)

        var explicitApplied: String? = null
        val explicit = WindowsGraphicsGuard.prepare(
            appRoot = root,
            isWindows = true,
            explicitProp = "SOFTWARE",
            applyProperty = { explicitApplied = it },
            installShutdownHook = false
        )
        assertNull(explicitApplied)
        assertEquals("SOFTWARE", explicit?.api)
    }
}
