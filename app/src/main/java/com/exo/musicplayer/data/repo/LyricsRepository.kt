package com.exo.musicplayer.data.repo

import android.content.Context
import com.exo.musicplayer.data.db.Lyrics
import com.exo.musicplayer.data.db.MusicDatabase
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.lyrics.GeniusLyricsProvider
import com.exo.musicplayer.data.lyrics.KuGouLyricsProvider
import com.exo.musicplayer.data.lyrics.LrcLibProvider
import com.exo.musicplayer.data.lyrics.LyricsProviderChain
import com.exo.musicplayer.data.lyrics.MusixmatchLyricsProvider
import com.exo.musicplayer.data.lyrics.NeteaseLyricsProvider
import com.exo.musicplayer.data.lyrics.QQMusicLyricsProvider
import com.exo.musicplayer.data.lyrics.LyricsFetch
import com.exo.musicplayer.data.prefs.AppPrefs
import kotlinx.coroutines.flow.Flow

class LyricsRepository(context: Context, private val prefs: AppPrefs) {

    private val db = MusicDatabase.get(context.applicationContext)
    private val dao = db.lyricsDao()
    private val musixmatchProvider = MusixmatchLyricsProvider(tokenProvider = { prefs.musixmatchToken.value })
    // Ordered by synced LRC quality and reliability:
    // LRCLIB -> KuGou -> NetEase -> Genius -> QQ Music -> Musixmatch (user-token only).
    private val chain = LyricsProviderChain(
        listOf(
            LrcLibProvider(),
            KuGouLyricsProvider(),
            NeteaseLyricsProvider(),
            GeniusLyricsProvider(),
            QQMusicLyricsProvider(),
            musixmatchProvider
        ),
        isOn = { label ->
            label !in prefs.lyricsProvidersOff.value &&
                (label != "Musixmatch" || prefs.musixmatchToken.value.isNotBlank())
        }
    )

    /** Removes any stale lyrics saved from a retired provider (e.g. anonymous Musixmatch) and unmarks those tracks. */
    suspend fun purgeSourceOnce(source: String) {
        if (prefs.musixmatchPurged) return
        db.trackDao().clearLyricsCheckedForSource(source)
        dao.deleteBySource(source)
        prefs.markMusixmatchPurged()
    }

    /** The lyrics services, in the order they are asked, for Settings. */
    val providers: List<String> get() = chain.labels

    suspend fun verifyMusixmatchToken(token: String): MusixmatchLyricsProvider.TokenCheckResult =
        musixmatchProvider.verifyToken(token)

    fun observe(trackId: Long): Flow<Lyrics?> = dao.observe(trackId)

    suspend fun find(trackId: Long): Lyrics? = dao.find(trackId)

    /**
     * Looks up lyrics online and stores them.
     *
     * Lyrics the user typed themselves are never replaced by a fetch: they were
     * entered precisely because the automatic lookup was wrong or empty, so
     * silently overwriting them would undo deliberate work. [force] still won't
     * clobber a manual entry — deleting it is the explicit way to start over.
     */
    suspend fun fetch(
        track: Track,
        force: Boolean = false,
        excludeProviders: Set<String> = emptySet(),
        customTitle: String? = null,
        customArtist: String? = null
    ): LyricsFetch {
        val existing = dao.find(track.id)
        val explicitCustom = !customTitle.isNullOrBlank()
        if (existing != null && existing.isManual && !explicitCustom) {
            return LyricsFetch.Found(existing.plainText, existing.syncedText)
        }
        if (existing != null && !force && !explicitCustom && excludeProviders.isEmpty()) {
            return LyricsFetch.Found(existing.plainText, existing.syncedText)
        }

        // What gets searched for follows the setting - the tags as they are,
        // a tidied title, the file name, or a pattern - unless the user supplied
        // a custom title/artist override in the Lyrics panel.
        val (title, artist) = if (explicitCustom) {
            customTitle!!.trim() to customArtist?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            val fileName = (track.originalName ?: track.title).substringBeforeLast('.')
            prefs.lyricsTerm.value.query(
                track.artist, track.title, track.album, fileName, prefs.lyricsPattern.value
            )
        }
        val (result, provider) = chain.fetch(
            title = title,
            artist = artist,
            album = if (explicitCustom) null else track.album,
            durationMs = track.durationMs,
            excludeProviders = excludeProviders
        )
        if (result is LyricsFetch.Found) {
            dao.upsert(
                Lyrics(
                    trackId = track.id,
                    plainText = result.plain,
                    syncedText = result.synced,
                    source = provider ?: Lyrics.SOURCE_FETCHED
                )
            )
        } else if (force && excludeProviders.isEmpty() && !explicitCustom && existing != null && !existing.isManual &&
            (result is LyricsFetch.NotFound || result is LyricsFetch.Instrumental)
        ) {
            dao.delete(track.id)
        }
        return result
    }

    /** Stores lyrics the user typed or pasted in. */
    suspend fun saveManual(trackId: Long, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            dao.delete(trackId)
            return
        }
        // Pasted text may already be in LRC format; keep the stamps if so.
        val looksSynced = Regex("""\[\d{1,3}:\d{2}""").containsMatchIn(trimmed)
        dao.upsert(
            Lyrics(
                trackId = trackId,
                plainText = if (looksSynced) stripStamps(trimmed) else trimmed,
                syncedText = if (looksSynced) trimmed else null,
                source = Lyrics.SOURCE_MANUAL
            )
        )
    }

    suspend fun delete(trackId: Long) = dao.delete(trackId)

    private fun stripStamps(lrc: String): String = lrc.lineSequence()
        .map { it.replace(Regex("""\[\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?]"""), "").trim() }
        .filter { it.isNotEmpty() && !Regex("""^\[[a-zA-Z#]+:.*]$""").matches(it) }
        .joinToString("\n")
}
