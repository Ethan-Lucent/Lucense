package com.exo.musicplayer.desktop

import com.exo.musicplayer.data.download.DownloadFormat
import com.exo.musicplayer.data.download.DownloadQuality
import com.exo.musicplayer.data.download.LinkResolver
import com.exo.musicplayer.data.lyrics.ProviderBreaker
import com.exo.musicplayer.data.net.Http
import com.exo.musicplayer.data.net.HttpTally
import com.exo.musicplayer.data.playlist.ParsedPlaylist
import com.exo.musicplayer.data.playlist.PlaylistEntry
import com.exo.musicplayer.data.playlist.PlaylistLinks
import com.exo.musicplayer.data.recognition.MetadataProvider
import com.exo.musicplayer.data.recognition.MetadataProviderChain
import com.exo.musicplayer.data.recognition.MetadataRunMemo
import com.exo.musicplayer.data.recognition.MusicMatch
import com.exo.musicplayer.data.youtube.PipedYouTubeBackend
import com.exo.musicplayer.data.youtube.YouTubeBackend
import com.exo.musicplayer.data.youtube.YouTubeLinkFinder
import com.exo.musicplayer.data.youtube.YouTubeSearch
import com.exo.musicplayer.data.youtube.YouTubeVideo
import com.exo.musicplayer.data.youtube.YtDlpFlatSearch
import com.exo.musicplayer.desktop.data.BulkOutcome
import com.exo.musicplayer.desktop.data.DesktopSettings
import com.exo.musicplayer.desktop.data.DownloadEngine
import com.exo.musicplayer.desktop.data.Downloader
import com.exo.musicplayer.desktop.data.YouTubeSignInSettings
import com.exo.musicplayer.desktop.data.workThroughQueue
import com.exo.musicplayer.desktop.download.DesktopYouTubeBackend
import com.exo.musicplayer.desktop.download.DownloadProgress
import com.exo.musicplayer.desktop.download.ToolStatus
import com.exo.musicplayer.desktop.download.YouTubeSignIn
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Timeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SpotifySoundCloudBulkTest {

    // ---- Spotify embed & Pathfinder parsing ----

    @Test
    fun parsesSpotifyTrackEmbedWithArtistsDurationAndCover() {
        val json = JSONObject(
            """
            {
              "props": { "pageProps": { "state": {
                "data": { "entity": {
                  "type": "track",
                  "name": "Never Gonna Give You Up",
                  "uri": "spotify:track:4cOdK2wGLETKBW3PvgPWqT",
                  "duration": 213573,
                  "artists": [{"name": "Rick Astley"}],
                  "visualIdentity": {
                    "image": [
                      {"url": "https://img/64.jpg", "maxWidth": 64},
                      {"url": "https://img/640.jpg", "maxWidth": 640}
                    ]
                  }
                } },
                "settings": { "session": { "accessToken": "tok" } }
              } } }
            }
            """.trimIndent()
        )
        val parsed = PlaylistLinks.parseSpotifyEmbed(json, "track", "4cOdK2wGLETKBW3PvgPWqT")
        assertNotNull(parsed)
        assertEquals(1, parsed.entries.size)
        val song = parsed.entries.first()
        assertEquals("Rick Astley", song.artist)
        assertEquals("Never Gonna Give You Up", song.title)
        assertEquals(213573L, song.durationMs)
        assertEquals("https://img/640.jpg", song.coverUrl)
        assertEquals("spotify:track:4cOdK2wGLETKBW3PvgPWqT", song.externalId)
    }

    @Test
    fun parsesSpotifyAlbumNormalizingNonBreakingSpacesAndInheritingCover() {
        val json = JSONObject(
            """
            {
              "props": { "pageProps": { "state": {
                "data": { "entity": {
                  "type": "album",
                  "name": "Global Warming",
                  "coverArt": { "sources": [
                    {"url": "https://img/300.jpg", "width": 300},
                    {"url": "https://img/640.jpg", "width": 640}
                  ] },
                  "trackList": [
                    {"uri": "spotify:track:t1", "title": "Global Warming", "subtitle": "Pitbull,\u00a0Sensato", "duration": 85400}
                  ]
                } }
              } } }
            }
            """.trimIndent()
        )
        val parsed = PlaylistLinks.parseSpotifyEmbed(json, "album", "alb1")
        assertNotNull(parsed)
        assertEquals("Global Warming", parsed.name)
        assertEquals(1, parsed.entries.size)
        assertEquals("Pitbull, Sensato", parsed.entries[0].artist)
        assertEquals("https://img/640.jpg", parsed.entries[0].coverUrl)
        assertEquals("spotify:track:t1", parsed.entries[0].externalId)
    }

    @Test
    fun parsesSpotifyPathfinderPageSkippingEpisodes() {
        val payload = """
            {
              "data": { "playlistV2": { "content": {
                "totalCount": 150,
                "items": [
                  { "itemV2": { "data": {
                    "__typename": "Track",
                    "uri": "spotify:track:abc",
                    "name": "Song Two",
                    "trackDuration": { "totalMilliseconds": 180000 },
                    "artists": { "items": [{"profile": {"name": "Artist A"}}, {"profile": {"name": "Artist B"}}] }
                  } } },
                  { "itemV2": { "data": { "__typename": "Episode", "name": "Podcast" } } }
                ]
              } } }
            }
        """.trimIndent()
        val page = PlaylistLinks.parseSpotifyPathfinderPage(payload)
        assertNotNull(page)
        assertEquals(150, page.totalCount)
        assertEquals(2, page.rawItemCount)
        assertEquals(1, page.entries.size)
        assertEquals("Artist A, Artist B", page.entries[0].artist)
        assertEquals("Song Two", page.entries[0].title)
        assertEquals(180000L, page.entries[0].durationMs)
        assertEquals("spotify:track:abc", page.entries[0].externalId)
    }

    // ---- SoundCloud API v2 assembly & link recognition ----

    @Test
    fun assemblesSoundCloudPlaylistWithBatchedStubsInOrder() {
        val resolved = JSONObject()
            .put("kind", "playlist")
            .put("title", "Chill Beats")
            .put(
                "tracks",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("id", 101L)
                            .put("title", "Artist One - Track One")
                            .put("duration", 120000L)
                            .put("permalink_url", "https://soundcloud.com/u/track-one")
                            .put("artwork_url", "https://i1.sndcdn.com/art-1-large.jpg")
                            .put("user", JSONObject().put("username", "Uploader1"))
                    )
                    .put(JSONObject().put("id", 202L))
                    .put(JSONObject().put("id", 303L))
            )

        val fetchedById = mapOf(
            303L to JSONObject()
                .put("id", 303L)
                .put("title", "Solo Title")
                .put("duration", 150000L)
                .put("permalink_url", "https://soundcloud.com/u/track-three")
                .put("user", JSONObject().put("username", "Uploader3")),
            202L to JSONObject()
                .put("id", 202L)
                .put("title", "Aerow - Slow Lane")
                .put("duration", 128074L)
                .put("permalink_url", "https://soundcloud.com/u/slow-lane")
                .put("user", JSONObject().put("username", "HIP DOZER"))
        )

        val playlist = PlaylistLinks.assembleSoundCloudPlaylist(resolved, fetchedById)
        assertEquals("Chill Beats", playlist.name)
        assertEquals(3, playlist.entries.size)

        assertEquals("Artist One", playlist.entries[0].artist)
        assertEquals("Track One", playlist.entries[0].title)
        assertEquals("https://i1.sndcdn.com/art-1-t500x500.jpg", playlist.entries[0].coverUrl)
        assertEquals("https://soundcloud.com/u/track-one", playlist.entries[0].link)
        assertEquals("soundcloud:101", playlist.entries[0].externalId)

        // Preserves playlist order (202 before 303 despite map order)
        assertEquals("Aerow", playlist.entries[1].artist)
        assertEquals("Slow Lane", playlist.entries[1].title)
        assertEquals("Uploader3", playlist.entries[2].artist)
        assertEquals("Solo Title", playlist.entries[2].title)
    }

    @Test
    fun recognizesShortLinksAndServiceTypes() {
        assertTrue(LinkResolver.isSpotify("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        assertTrue(LinkResolver.isSpotify("https://spotify.link/abc123"))
        assertTrue(LinkResolver.isSpotify("https://spoti.fi/xyz"))
        assertEquals(PlaylistLinks.Service.SPOTIFY, PlaylistLinks.serviceOf("https://spoti.fi/xyz"))

        assertTrue(LinkResolver.isSoundCloud("https://on.soundcloud.com/abc"))
        assertTrue(LinkResolver.isSoundCloudPlaylist("https://soundcloud.com/user/sets/my-set"))
        assertTrue(LinkResolver.isSoundCloudPlaylist("https://on.soundcloud.com/abc"))
        assertFalse(LinkResolver.isSoundCloudPlaylist("https://soundcloud.com/user/single-track"))
        assertTrue(PlaylistLinks.readsDirectly(PlaylistLinks.Service.SOUNDCLOUD))
    }

    // ---- Downloader routing: Spotify playlists & SoundCloud sets via yt-dlp ----

    @Test
    fun spotifyPlaylistDownloadsViaYtDlpWithoutSpotdl() = runBlocking {
        val dir = Files.createTempDirectory("lucense-spot-dl").toFile()
        val downloadedTargets = CopyOnWriteArrayList<String>()
        val spotdlCalled = AtomicInteger(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val ytBackend = object : YouTubeBackend {
                override val label = "fake-yt"
                override suspend fun search(query: String, limit: Int): List<YouTubeVideo> {
                    val key = if ("Alpha" in query) "vidAlpha111" else "vidBeta2222"
                    val title = if ("Alpha" in query) "Song Alpha" else "Song Beta"
                    return listOf(
                        YouTubeVideo(
                            id = key, title = title, channel = "Band - Topic",
                            channelVerified = true, channelAvatarUrl = null, viewCount = 100_000,
                            uploadedText = null, description = null, durationSeconds = 180,
                            isShort = false, source = label
                        )
                    )
                }
            }
            val fakeEngine = object : DownloadEngine {
                override suspend fun readLink(url: String) = PlaylistLinks.Outcome.Read(
                    ParsedPlaylist(
                        "My Spotify List",
                        listOf(
                            PlaylistEntry("Band", "Song Alpha", 180_000L, externalId = "spotify:test:${System.nanoTime()}-1"),
                            PlaylistEntry("Band", "Song Beta", 180_000L, externalId = "spotify:test:${System.nanoTime()}-2")
                        )
                    )
                )

                override suspend fun download(
                    target: String, destination: File, format: DownloadFormat?,
                    embedThumbnail: Boolean, wholePlaylist: Boolean, quality: DownloadQuality,
                    cutNonMusic: Boolean, onProgress: (DownloadProgress) -> Unit
                ): Result<List<File>> {
                    downloadedTargets += target
                    val f = File(destination, "${target.takeLast(8)}.mp3").apply { writeBytes(ByteArray(32)) }
                    return Result.success(listOf(f))
                }

                override suspend fun downloadSpotify(
                    url: String, destination: File, format: DownloadFormat?,
                    quality: DownloadQuality, onProgress: (DownloadProgress) -> Unit
                ): Result<List<File>> {
                    spotdlCalled.incrementAndGet()
                    return Result.failure(IllegalStateException("should not call spotdl"))
                }

                override suspend fun playlist(url: String): Pair<YtDlpFlatSearch.Playlist?, String?> = null to null
            }

            val downloader = makeDownloader(scope, dir, ytBackend, fakeEngine)
            val id = downloader.queueDownload("https://open.spotify.com/playlist/test123", song = null)
            assertNotNull(id)

            val done = waitForEntry(downloader, id)
            assertFalse(done.failed, "status=${done.status} note=${done.note}")
            assertEquals(0, spotdlCalled.get(), "should not invoke spotdl when embed succeeds")
            assertEquals(2, downloadedTargets.size)
            assertTrue(downloadedTargets.all { "youtube.com/watch?v=" in it })
            assertEquals("Spotify · My Spotify List", done.display)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun appleMusicSongAndPlaylistDownloadViaYouTubeWithoutPassingAppleUrlToYtDlp() = runBlocking {
        val dir = Files.createTempDirectory("lucense-apple-dl").toFile()
        val downloadedTargets = CopyOnWriteArrayList<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val ytBackend = object : YouTubeBackend {
                override val label = "fake-yt"
                override suspend fun search(query: String, limit: Int): List<YouTubeVideo> {
                    val key = if ("Blinding" in query) "vidBlind111" else "vidHeart222"
                    val title = if ("Blinding" in query) "Blinding Lights" else "Heartless"
                    return listOf(
                        YouTubeVideo(
                            id = key, title = title, channel = "The Weeknd - Topic",
                            channelVerified = true, channelAvatarUrl = null, viewCount = 500_000,
                            uploadedText = null, description = null, durationSeconds = 200,
                            isShort = false, source = label
                        )
                    )
                }
            }
            val fakeEngine = object : DownloadEngine {
                override suspend fun readLink(url: String): PlaylistLinks.Outcome =
                    if ("?i=" in url) {
                        PlaylistLinks.Outcome.Read(
                            ParsedPlaylist(
                                "Blinding Lights",
                                listOf(
                                    PlaylistEntry(
                                        "The Weeknd", "Blinding Lights", 200_000L,
                                        coverUrl = "https://is1-ssl.mzstatic.com/art/500x500bb.jpg",
                                        externalId = "apple:test:${System.nanoTime()}-single"
                                    )
                                )
                            )
                        )
                    } else {
                        PlaylistLinks.Outcome.Read(
                            ParsedPlaylist(
                                "After Hours",
                                listOf(
                                    PlaylistEntry("The Weeknd", "Blinding Lights", 200_000L, externalId = "apple:test:${System.nanoTime()}-1"),
                                    PlaylistEntry("The Weeknd", "Heartless", 198_000L, externalId = "apple:test:${System.nanoTime()}-2")
                                )
                            )
                        )
                    }

                override suspend fun download(
                    target: String, destination: File, format: DownloadFormat?,
                    embedThumbnail: Boolean, wholePlaylist: Boolean, quality: DownloadQuality,
                    cutNonMusic: Boolean, onProgress: (DownloadProgress) -> Unit
                ): Result<List<File>> {
                    downloadedTargets += target
                    val f = File(destination, "${target.takeLast(8)}.mp3").apply { writeBytes(ByteArray(32)) }
                    return Result.success(listOf(f))
                }

                override suspend fun downloadSpotify(
                    url: String, destination: File, format: DownloadFormat?,
                    quality: DownloadQuality, onProgress: (DownloadProgress) -> Unit
                ): Result<List<File>> = Result.failure(IllegalStateException("should not call spotdl for Apple Music"))

                override suspend fun playlist(url: String): Pair<YtDlpFlatSearch.Playlist?, String?> = null to null
            }

            val downloader = makeDownloader(scope, dir, ytBackend, fakeEngine)

            // 1. Single Apple Music song (?i=...)
            val singleId = downloader.queueDownload("https://music.apple.com/us/album/after-hours/1499378108?i=1499378607", song = null)
            assertNotNull(singleId)
            val singleDone = waitForEntry(downloader, singleId)
            assertFalse(singleDone.failed, "single status=${singleDone.status}")
            assertEquals("YouTube · Blinding Lights", singleDone.display)

            // 2. Full Apple Music album
            val albumId = downloader.queueDownload("https://music.apple.com/us/album/after-hours/1499378108", song = null)
            assertNotNull(albumId)
            val albumDone = waitForEntry(downloader, albumId)
            assertFalse(albumDone.failed, "album status=${albumDone.status}")
            assertEquals("Apple Music · After Hours", albumDone.display)

            // Never hand a raw music.apple.com URL to yt-dlp!
            assertEquals(3, downloadedTargets.size)
            assertTrue(downloadedTargets.all { "youtube.com/watch?v=" in it && "apple.com" !in it })
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun soundCloudSetDownloadsTracksDirectlyInParallel() = runBlocking {
        val dir = Files.createTempDirectory("lucense-sc-dl").toFile()
        val downloadedTargets = CopyOnWriteArrayList<String>()
        val searchCalls = AtomicInteger(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val ytBackend = object : YouTubeBackend {
                override val label = "fake-yt"
                override suspend fun search(query: String, limit: Int): List<YouTubeVideo> {
                    searchCalls.incrementAndGet()
                    return emptyList()
                }
            }
            val fakeEngine = object : DownloadEngine {
                override suspend fun readLink(url: String) = PlaylistLinks.Outcome.Read(
                    ParsedPlaylist(
                        "Lo-Fi Set",
                        listOf(
                            PlaylistEntry("DJ A", "Track 1", 120_000L, link = "https://soundcloud.com/a/t1", externalId = "sc:test:${System.nanoTime()}-1"),
                            PlaylistEntry("DJ B", "Track 2", 140_000L, link = "https://soundcloud.com/b/t2", externalId = "sc:test:${System.nanoTime()}-2")
                        )
                    )
                )

                override suspend fun download(
                    target: String, destination: File, format: DownloadFormat?,
                    embedThumbnail: Boolean, wholePlaylist: Boolean, quality: DownloadQuality,
                    cutNonMusic: Boolean, onProgress: (DownloadProgress) -> Unit
                ): Result<List<File>> {
                    downloadedTargets += target
                    val f = File(destination, "${target.substringAfterLast('/')}.mp3").apply { writeBytes(ByteArray(32)) }
                    return Result.success(listOf(f))
                }

                override suspend fun downloadSpotify(
                    url: String, destination: File, format: DownloadFormat?,
                    quality: DownloadQuality, onProgress: (DownloadProgress) -> Unit
                ): Result<List<File>> = Result.failure(IllegalStateException("unused"))

                override suspend fun playlist(url: String): Pair<YtDlpFlatSearch.Playlist?, String?> = null to null
            }

            val downloader = makeDownloader(scope, dir, ytBackend, fakeEngine)
            val id = downloader.queueDownload("https://soundcloud.com/dj/sets/lofi", song = null)
            assertNotNull(id)

            val done = waitForEntry(downloader, id)
            assertFalse(done.failed, "status=${done.status}")
            assertEquals(0, searchCalls.get(), "SoundCloud tracks have direct links and must not search YouTube")
            assertEquals(setOf("https://soundcloud.com/a/t1", "https://soundcloud.com/b/t2"), downloadedTargets.toSet())
            assertEquals("SoundCloud · Lo-Fi Set", done.display)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    // ---- Bulk optimizations: Piped cooldown, Metadata breaker/memo/cancel, BulkRun pacing ----

    @Test
    fun pipedCoolsDownDeadInstancesAndPromotesHealthyOne() = runBlocking {
        val now = AtomicLong(1_000L)
        val hits = ConcurrentHashMapCount()
        val deadAttempted = java.util.concurrent.CountDownLatch(1)
        val backend = PipedYouTubeBackend(
            instances = listOf("https://dead.example", "https://good.example"),
            cooldownMs = 60_000L,
            clock = { now.get() },
            fetch = { url ->
                val host = url.substringBefore("/search")
                hits.inc(host)
                if (host == "https://dead.example") {
                    deadAttempted.countDown()
                    null
                } else {
                    deadAttempted.await(2, java.util.concurrent.TimeUnit.SECONDS)
                    """{"items":[{"type":"stream","title":"Song","url":"/watch?v=abc12345678","uploaderName":"Artist","duration":200}]}"""
                }
            }
        )

        val first = backend.search("song", 5)
        assertEquals(1, first.size)
        assertEquals(1, hits.get("https://dead.example"))
        assertEquals(1, hits.get("https://good.example"))

        // Second & third queries must skip dead.example completely!
        assertEquals(1, backend.search("song 2", 5).size)
        assertEquals(1, backend.search("song 3", 5).size)
        assertEquals(1, hits.get("https://dead.example"), "dead instance must stay on cooldown")
        assertEquals(3, hits.get("https://good.example"))
    }

    @Test
    fun metadataChainCircuitBreakerAndMemoSkipRedundantWork() = runBlocking {
        val deadCalls = AtomicInteger(0)
        val fastCalls = AtomicInteger(0)
        val deadProvider = object : MetadataProvider {
            override val label = "Dead"
            override suspend fun search(query: String, limit: Int): List<MusicMatch> {
                deadCalls.incrementAndGet()
                Http.get("http://127.0.0.1:1/fail")
                return emptyList()
            }
        }
        val fastProvider = object : MetadataProvider {
            override val label = "Fast"
            override suspend fun search(query: String, limit: Int): List<MusicMatch> {
                fastCalls.incrementAndGet()
                return listOf(
                    MusicMatch(
                        title = "Song", artist = "Artist", album = "Album",
                        genre = "Rock", releaseYear = 2020,
                        artworkUrl = "https://img/cover.jpg", source = MusicMatch.Source.SEARCH,
                        provider = "Fast"
                    )
                )
            }
        }
        val breaker = ProviderBreaker(threshold = 2, pauseMs = 60_000L)
        val chain = MetadataProviderChain(listOf(fastProvider, deadProvider), breaker = breaker)
        val memo = MetadataRunMemo()

        // First call caches result in memo; repeated identical call hits memo with 0 provider calls.
        val d1 = chain.findDetails("Artist", "Song", patienceMs = 50, giveUpMs = 2_000, reach = HttpTally(), memo = memo)
        assertNotNull(d1)
        assertEquals("Album", d1.album)
        val callsAfterFirst = fastCalls.get()

        val d2 = chain.findDetails("Artist", "Song", patienceMs = 50, giveUpMs = 2_000, reach = HttpTally(), memo = memo)
        assertEquals(d1, d2)
        assertEquals(callsAfterFirst, fastCalls.get(), "memo must prevent duplicate provider calls")

        // Repeated failures on deadProvider trip the breaker (fresh breaker so any
        // failure already observed during the parallel call above doesn't pre-increment it).
        val solo = MetadataProviderChain(listOf(deadProvider), breaker = ProviderBreaker(threshold = 2, pauseMs = 60_000L))
        deadCalls.set(0)
        repeat(5) { i ->
            val reach = HttpTally()
            solo.findDetails("Artist", "Other $i", patienceMs = 50, giveUpMs = 2_000, reach = reach)
            assertEquals(0, reach.reached)
        }
        assertEquals(2, deadCalls.get(), "breaker must stop calling dead provider after threshold=2")
    }

    @Test
    fun bulkRunDoesNotSleepPaceMsForAlreadyHadTracks() = runBlocking {
        val songs = (1..20).map { "/music/track$it.mp3" }
        val started = System.nanoTime()
        val tally = workThroughQueue(
            queue = songs,
            workers = 1,
            label = { it },
            onProgress = {},
            paceMs = 200L
        ) { BulkOutcome.ALREADY_HAD }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(20, tally.alreadyHad)
        // Without the fix, 19 sleeps * 200ms = 3,800ms; with the fix it finishes in < 500ms.
        assertTrue(elapsedMs < 1_000L, "ALREADY_HAD tracks must not pay paceMs sleep (took ${elapsedMs} ms)")
    }

    @Test
    fun artistProfileSkipsLibraryDuplicatesAndCatalogDuplicates() = runBlocking {
        val dir = Files.createTempDirectory("lucense-artist-dl").toFile()
        val downloadedTargets = CopyOnWriteArrayList<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val ytBackend = object : YouTubeBackend {
                override val label = "fake-yt"
                override suspend fun search(query: String, limit: Int): List<YouTubeVideo> = emptyList()
            }
            val fakeEngine = object : DownloadEngine {
                override suspend fun readLink(url: String) = PlaylistLinks.Outcome.Read(
                    ParsedPlaylist(
                        "Flume",
                        listOf(
                            PlaylistEntry("Flume", "Never Be Like You", 233_000L, link = "https://soundcloud.com/flume/nbly", externalId = "sc:artist:1"),
                            PlaylistEntry("Flume", "Never Be Like You (Official Audio)", 233_500L, link = "https://soundcloud.com/flume/nbly-2", externalId = "sc:artist:2"),
                            PlaylistEntry("Flume", "Say It", 262_000L, link = "https://soundcloud.com/flume/say-it", externalId = "sc:artist:3")
                        )
                    )
                )

                override suspend fun download(
                    target: String, destination: File, format: DownloadFormat?,
                    embedThumbnail: Boolean, wholePlaylist: Boolean, quality: DownloadQuality,
                    cutNonMusic: Boolean, onProgress: (DownloadProgress) -> Unit
                ): Result<List<File>> {
                    downloadedTargets += target
                    val f = File(destination, "${target.substringAfterLast('/')}.mp3").apply { writeBytes(ByteArray(32)) }
                    return Result.success(listOf(f))
                }

                override suspend fun downloadSpotify(
                    url: String, destination: File, format: DownloadFormat?,
                    quality: DownloadQuality, onProgress: (DownloadProgress) -> Unit
                ): Result<List<File>> = Result.failure(IllegalStateException("unused"))

                override suspend fun playlist(url: String): Pair<YtDlpFlatSearch.Playlist?, String?> = null to null
            }

            val existing = listOf(
                com.exo.musicplayer.data.library.DuplicateMatcher.LibraryTrackRef("Flume", "Never Be Like You", 233_000L)
            )
            val downloader = makeDownloader(scope, dir, ytBackend, fakeEngine, existingTracks = { existing })
            val id = downloader.queueDownload("https://soundcloud.com/flume", song = null)
            assertNotNull(id)

            val done = waitForEntry(downloader, id)
            assertFalse(done.failed, "status=${done.status} note=${done.note}")
            assertEquals(listOf("https://soundcloud.com/flume/say-it"), downloadedTargets.toList())
            assertTrue(done.status.contains("Saved 1 of 1"), "Unexpected status: ${done.status}")
            assertTrue(done.status.contains("1 already in library"), "Unexpected status: ${done.status}")
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    private class ConcurrentHashMapCount {
        private val m = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
        fun inc(k: String) = m.computeIfAbsent(k) { AtomicInteger() }.incrementAndGet()
        fun get(k: String) = m[k]?.get() ?: 0
    }

    private fun makeDownloader(
        scope: CoroutineScope,
        dir: File,
        ytBackend: YouTubeBackend,
        engine: DownloadEngine,
        existingTracks: () -> List<com.exo.musicplayer.data.library.DuplicateMatcher.LibraryTrackRef> = { emptyList() }
    ): Downloader {
        val settings = DesktopSettings(java.util.prefs.Preferences.userRoot().node("lucense-test-${System.nanoTime()}"))
        settings.downloadDir = dir.absolutePath
        val signIn = YouTubeSignInSettings(scope, settings)
        return Downloader(
            scope = scope,
            settings = settings,
            youtubeBackend = DesktopYouTubeBackend(),
            linkFinder = YouTubeLinkFinder(YouTubeSearch(listOf(ytBackend))),
            signIn = signIn,
            addToLibrary = {},
            rescan = {},
            engine = engine,
            existingTracks = existingTracks
        ).apply {
            tools = ToolStatus(ytDlp = true, ffmpeg = true, spotdl = false, jsEngine = true)
        }
    }

    private suspend fun waitForEntry(downloader: Downloader, id: Long): com.exo.musicplayer.desktop.data.DownloadEntry {
        repeat(200) {
            val entry = downloader.downloads.firstOrNull { it.id == id }
            if (entry != null && entry.done) return entry
            delay(50)
        }
        error("Download entry $id did not finish in time: ${downloader.downloads.firstOrNull { it.id == id }}")
    }
}
