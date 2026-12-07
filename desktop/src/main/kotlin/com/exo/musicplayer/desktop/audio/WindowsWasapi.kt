package com.exo.musicplayer.desktop.audio

import com.exo.musicplayer.desktop.data.ToolPaths
import com.exo.musicplayer.desktop.system.Platform
import com.sun.jna.Native
import com.sun.jna.WString
import com.sun.jna.win32.StdCallLibrary
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.SourceDataLine

/**
 * Abstract audio sink used by [PlaybackEngine], implemented either by Java Sound's
 * [SourceDataLine] or by Lucense's native Windows WASAPI bridge ([WindowsWasapi]).
 */
interface AudioOutput {
    val format: AudioFormat
    val bufferSize: Int
    fun available(): Int
    fun queuedFrames(): Int
    val longFramePosition: Long
    fun isInvalidated(): Boolean
    fun write(bytes: ByteArray, offset: Int, length: Int): Int
    fun start()
    fun stop()
    fun flush()
    fun drain()
    fun close()
}

/** [AudioOutput] backed by a Java Sound [SourceDataLine] (Linux / macOS / Windows DirectSound fallback). */
class JavaSoundAudioOutput(private val line: SourceDataLine) : AudioOutput {
    override val format: AudioFormat get() = line.format
    override val bufferSize: Int get() = line.bufferSize
    override fun available(): Int = line.available()
    override fun queuedFrames(): Int =
        try {
            (line.bufferSize - line.available()) / line.format.frameSize.coerceAtLeast(1)
        } catch (_: Exception) {
            0
        }

    override val longFramePosition: Long
        get() = runCatching { line.longFramePosition }.getOrDefault(-1L)

    override fun isInvalidated(): Boolean = !line.isOpen
    override fun write(bytes: ByteArray, offset: Int, length: Int): Int = line.write(bytes, offset, length)
    override fun start() = line.start()
    override fun stop() = line.stop()
    override fun flush() = line.flush()
    override fun drain() = line.drain()
    override fun close() = line.close()
}

/**
 * Native Windows WASAPI Shared-Mode audio bridge (`lucense-wasapi.dll`).
 *
 * Replaces Java 21's legacy DirectSound backend (`dsound.dll`) on Windows so audio
 * renders on an MMCSS `"Pro Audio"` real-time thread fed from an event-driven ring
 * buffer, immune to JVM/G1GC pauses and EcoQoS process throttling.
 */
object WindowsWasapi {

    private interface NativeWasapi : StdCallLibrary {
        fun lucense_wasapi_init(): Int
        fun lucense_wasapi_list_devices(buf: CharArray, bufChars: Int): Int
        fun lucense_wasapi_default_rate(): Int
        fun lucense_wasapi_open(deviceId: WString?, sampleRate: Int, channels: Int, bufferMs: Int): Long
        fun lucense_wasapi_write(handle: Long, data: ByteArray, length: Int): Int
        fun lucense_wasapi_available(handle: Long): Int
        fun lucense_wasapi_buffer_size(handle: Long): Int
        fun lucense_wasapi_frame_position(handle: Long): Long
        fun lucense_wasapi_queued_frames(handle: Long): Int
        fun lucense_wasapi_is_invalidated(handle: Long): Int
        fun lucense_wasapi_pause(handle: Long)
        fun lucense_wasapi_resume(handle: Long)
        fun lucense_wasapi_flush(handle: Long)
        fun lucense_wasapi_drain(handle: Long)
        fun lucense_wasapi_close(handle: Long)
    }

    data class WasapiDevice(val id: String, val name: String)

    private const val DEVICE_BUF_CHARS = 16_384

    private val loggedReady = AtomicBoolean(false)

    private val bridge: NativeWasapi? by lazy {
        if (!Platform.isWindows) return@lazy null
        val dll = ToolPaths.wasapiDll?.takeIf { it.isFile } ?: return@lazy null
        runCatching {
            val lib = Native.load(dll.absolutePath, NativeWasapi::class.java)
            if (lib.lucense_wasapi_init() == 1) {
                if (loggedReady.compareAndSet(false, true)) {
                    System.err.println("Lucense: using native Windows WASAPI (Shared)")
                }
                lib
            } else {
                System.err.println("Lucense: Windows WASAPI init failed; falling back to DirectSound")
                null
            }
        }.onFailure { err ->
            System.err.println("Lucense: Windows WASAPI unavailable (${err.message}); falling back to DirectSound")
        }.getOrNull()
    }

    /** True on Windows when `lucense-wasapi.dll` loaded and initialized cleanly. */
    fun isAvailable(): Boolean = bridge != null

    /** Active Windows WASAPI audio render endpoints. */
    fun listDevices(): List<WasapiDevice> {
        val lib = bridge ?: return emptyList()
        val buf = CharArray(DEVICE_BUF_CHARS)
        val chars = runCatching { lib.lucense_wasapi_list_devices(buf, buf.size) }.getOrDefault(-1)
        if (chars <= 0) return emptyList()
        return parseDeviceList(String(buf, 0, chars))
    }

    internal fun parseDeviceList(raw: String): List<WasapiDevice> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) return@mapNotNull null
                val id = line.substring(0, tab).trim()
                val name = line.substring(tab + 1).trim()
                if (id.isEmpty() || name.isEmpty()) null else WasapiDevice(id = id, name = name)
            }
            .toList()
    }

    /** Shared-mode mixer sample rate of the default Windows playback endpoint, or null. */
    fun defaultSampleRate(): Int? {
        val lib = bridge ?: return null
        return runCatching { lib.lucense_wasapi_default_rate() }.getOrNull()?.takeIf { it > 0 }
    }

    /** Opens a WASAPI stream targeting [deviceId] (null/blank for system default) at [format]. */
    fun open(deviceId: String?, format: AudioFormat, bufferMs: Int = 280): AudioOutput? {
        val lib = bridge ?: return null
        val target = deviceId?.takeIf { it.isNotBlank() }?.let(::WString)
        val handle = runCatching {
            lib.lucense_wasapi_open(target, format.sampleRate.toInt(), format.channels, bufferMs)
        }.getOrDefault(0L)
        if (handle == 0L) return null
        return WasapiAudioOutput(lib, handle, format)
    }

    private class WasapiAudioOutput(
        private val lib: NativeWasapi,
        handle: Long,
        override val format: AudioFormat
    ) : AudioOutput {
        @Volatile private var handle: Long = handle
        override val bufferSize: Int = lib.lucense_wasapi_buffer_size(handle)

        override fun available(): Int {
            val h = handle
            if (h == 0L) return -1
            return lib.lucense_wasapi_available(h)
        }

        override fun queuedFrames(): Int {
            val h = handle
            if (h == 0L) return 0
            return lib.lucense_wasapi_queued_frames(h)
        }

        override val longFramePosition: Long
            get() {
                val h = handle
                return if (h == 0L) -1L else lib.lucense_wasapi_frame_position(h)
            }

        override fun isInvalidated(): Boolean {
            val h = handle
            return h == 0L || lib.lucense_wasapi_is_invalidated(h) != 0
        }

        override fun write(bytes: ByteArray, offset: Int, length: Int): Int {
            val h = handle
            if (h == 0L || length <= 0) return if (h == 0L) -1 else 0
            val slice = if (offset == 0) bytes else bytes.copyOfRange(offset, offset + length)
            return lib.lucense_wasapi_write(h, slice, length)
        }

        override fun start() {
            val h = handle
            if (h != 0L) lib.lucense_wasapi_resume(h)
        }

        override fun stop() {
            val h = handle
            if (h != 0L) lib.lucense_wasapi_pause(h)
        }

        override fun flush() {
            val h = handle
            if (h != 0L) lib.lucense_wasapi_flush(h)
        }

        override fun drain() {
            val h = handle
            if (h != 0L) lib.lucense_wasapi_drain(h)
        }

        @Synchronized
        override fun close() {
            val h = handle
            if (h == 0L) return
            handle = 0L
            lib.lucense_wasapi_close(h)
        }
    }
}
