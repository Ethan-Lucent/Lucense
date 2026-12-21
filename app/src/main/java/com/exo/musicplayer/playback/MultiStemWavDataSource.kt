package com.exo.musicplayer.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.exo.musicplayer.data.audio.StemKind
import com.exo.musicplayer.data.audio.StemMixState
import com.exo.musicplayer.data.audio.StemWavIo
import java.io.RandomAccessFile
import kotlin.math.exp

/**
 * Custom Media3 [DataSource] that reads 4 cached 16-bit stereo WAV stem files in exact
 * lockstep, synthesizes a virtual 44-byte WAV header, supports O(1) seeking, and mixes
 * live stem gains with 20 ms exponential smoothing.
 *
 * URI format: `lucense-stems://<trackKey>`
 */
@UnstableApi
class MultiStemWavDataSource(
    private val lookup: (String) -> AndroidStemFiles?,
    private val mixProvider: () -> StemMixState
) : BaseDataSource(/* isNetwork = */ false) {

    private var uri: Uri? = null
    private var header: ByteArray = ByteArray(0)
    private var files: Array<RandomAccessFile?> = arrayOfNulls(6)
    private var dataOffsets: LongArray = LongArray(6)
    private var stemCount: Int = 4
    private var hasExtended: Boolean = false
    private var totalDataBytes: Long = 0L
    private var position: Long = 0L
    private var opened = false

    private var rawBuf = Array(6) { ByteArray(0) }
    private var curGains = FloatArray(6) { 1f }
    private var gainsInitialized = false
    private var glide = 0.00113f // ~20 ms @ 44.1 kHz

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val u = dataSpec.uri
        uri = u
        val key = u.host ?: u.lastPathSegment ?: error("Missing stem key in $u")
        val stems = lookup(key) ?: error("Cached AI stems missing for $key")
        hasExtended = stems.hasExtendedStems
        val paths = if (hasExtended) {
            listOf(stems.vocals, stems.drums, stems.bass, stems.other, stems.guitar!!, stems.piano!!)
        } else {
            listOf(stems.vocals, stems.drums, stems.bass, stems.other)
        }
        stemCount = paths.size
        var maxData = 0L
        var rate = StemWavIo.SAMPLE_RATE
        for (i in 0 until stemCount) {
            val info = StemWavIo.inspectWav(paths[i])
            dataOffsets[i] = info.dataOffset
            rate = info.sampleRate
            maxData = maxOf(maxData, info.dataSize)
            files[i] = RandomAccessFile(paths[i], "r")
        }
        for (i in stemCount until 6) {
            files[i] = null
            dataOffsets[i] = 0L
        }
        glide = (1.0 - exp(-1.0 / (0.020 * rate.coerceAtLeast(8_000)))).toFloat()
        totalDataBytes = maxData - (maxData % 4L)
        header = StemWavIo.makeStereoWav16Header(totalDataBytes, rate)
        val totalLen = header.size.toLong() + totalDataBytes
        position = dataSpec.position.coerceIn(0L, totalLen)
        seekStemFiles(position)
        gainsInitialized = false
        opened = true
        transferStarted(dataSpec)
        val remaining = totalLen - position
        return if (dataSpec.length != C.LENGTH_UNSET.toLong()) minOf(dataSpec.length, remaining) else remaining
    }

    private fun seekStemFiles(virtualPos: Long) {
        val pcmPos = (virtualPos - header.size).coerceAtLeast(0L)
        val aligned = pcmPos - (pcmPos % 4L)
        for (i in 0 until stemCount) {
            files[i]?.let { raf ->
                val target = (dataOffsets[i] + aligned).coerceAtMost(raf.length())
                raf.seek(target)
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val totalLen = header.size.toLong() + totalDataBytes
        if (position >= totalLen) return C.RESULT_END_OF_INPUT

        // First serve virtual WAV header bytes.
        if (position < header.size) {
            val hPos = position.toInt()
            val toCopy = minOf(length, header.size - hPos)
            System.arraycopy(header, hPos, buffer, offset, toCopy)
            position += toCopy
            bytesTransferred(toCopy)
            return toCopy
        }

        // Then serve frame-aligned 16-bit LE stereo mixed PCM.
        val pcmRemaining = (totalLen - position).toInt()
        val want = minOf(length, pcmRemaining)
        val aligned = want - (want % 4)
        if (aligned <= 0) return C.RESULT_END_OF_INPUT

        val mix = mixProvider()
        val targets = floatArrayOf(
            mix.effectiveGain(StemKind.VOCALS, supportsExtended = hasExtended),
            mix.effectiveGain(StemKind.DRUMS, supportsExtended = hasExtended),
            mix.effectiveGain(StemKind.BASS, supportsExtended = hasExtended),
            mix.effectiveGain(StemKind.OTHER, supportsExtended = hasExtended),
            if (hasExtended) mix.effectiveGain(StemKind.GUITAR, supportsExtended = true) else 0f,
            if (hasExtended) mix.effectiveGain(StemKind.PIANO, supportsExtended = true) else 0f
        )
        if (!gainsInitialized) {
            for (s in 0 until stemCount) curGains[s] = targets[s]
            gainsInitialized = true
        }

        val readLens = IntArray(stemCount)
        for (s in 0 until stemCount) {
            if (rawBuf[s].size < aligned) rawBuf[s] = ByteArray(aligned)
            val raf = files[s]
            val got = if (raf != null) raf.read(rawBuf[s], 0, aligned).coerceAtLeast(0) else 0
            readLens[s] = got
        }

        val maxGot = readLens.maxOrNull() ?: 0
        if (maxGot <= 0) return C.RESULT_END_OF_INPUT
        val outBytes = maxGot - (maxGot % 4)
        if (outBytes <= 0) return C.RESULT_END_OF_INPUT

        var p = 0
        while (p + 3 < outBytes) {
            for (s in 0 until stemCount) {
                curGains[s] += (targets[s] - curGains[s]) * glide
            }
            var sumL = 0f
            var sumR = 0f
            for (s in 0 until stemCount) {
                if (p + 3 < readLens[s]) {
                    val b = rawBuf[s]
                    val l = ((b[p].toInt() and 0xFF) or (b[p + 1].toInt() shl 8)).toShort()
                    val r = ((b[p + 2].toInt() and 0xFF) or (b[p + 3].toInt() shl 8)).toShort()
                    val g = curGains[s]
                    sumL += l * g
                    sumR += r * g
                }
            }
            val outL = sumL.toInt().coerceIn(-32_768, 32_767)
            val outR = sumR.toInt().coerceIn(-32_768, 32_767)
            buffer[offset + p] = outL.toByte()
            buffer[offset + p + 1] = (outL shr 8).toByte()
            buffer[offset + p + 2] = outR.toByte()
            buffer[offset + p + 3] = (outR shr 8).toByte()
            p += 4
        }

        position += outBytes
        bytesTransferred(outBytes)
        return outBytes
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        for (i in files.indices) {
            runCatching { files[i]?.close() }
            files[i] = null
        }
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}

/**
 * Wraps a default Media3 [DataSource.Factory] and routes `lucense-stems://` URIs to
 * [MultiStemWavDataSource] while passing all other URIs through unchanged.
 */
@UnstableApi
class StemRoutingDataSourceFactory(
    private val delegate: DataSource.Factory,
    private val lookup: (String) -> AndroidStemFiles?,
    private val mixProvider: () -> StemMixState
) : DataSource.Factory {
    override fun createDataSource(): DataSource = RoutingDataSource(delegate.createDataSource(), lookup, mixProvider)

    private class RoutingDataSource(
        private val fallback: DataSource,
        private val lookup: (String) -> AndroidStemFiles?,
        private val mixProvider: () -> StemMixState
    ) : DataSource {
        private var active: DataSource? = null

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            fallback.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val ds = if (dataSpec.uri.scheme == AndroidAiStemSeparator.SCHEME) {
                MultiStemWavDataSource(lookup, mixProvider)
            } else {
                fallback
            }
            active = ds
            return ds.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

        override fun getUri(): Uri? = active?.uri

        override fun close() {
            active?.close()
            active = null
        }
    }
}
