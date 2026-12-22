package com.exo.musicplayer.desktop

import com.exo.musicplayer.desktop.data.Backup
import com.exo.musicplayer.desktop.data.BackupTrackMatcher
import com.exo.musicplayer.desktop.data.DesktopQueueMemory
import com.exo.musicplayer.desktop.data.DesktopSettings
import com.exo.musicplayer.desktop.data.DesktopStore
import com.exo.musicplayer.desktop.data.PlayEventRow
import com.exo.musicplayer.desktop.data.StoredMarkRow
import com.exo.musicplayer.desktop.library.DesktopTrack
import java.io.File
import java.nio.file.Files
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BackupCompleteTest {

    private fun tempDir(prefix: String): File =
        Files.createTempDirectory(prefix).toFile().also { it.deleteOnExit() }

    private fun testPrefs(name: String): Preferences {
        val node = Preferences.userRoot().node("com/exo/musicplayer/test/$name-${System.nanoTime()}")
        return node
    }

    private val dotaRemixFilename: String
        get() = if (System.getProperty("os.name").lowercase().contains("win")) {
            "Basshunter - Dota ｜ Agartha Remix.mp3"
        } else {
            "Basshunter - Dota | Agartha Remix.mp3"
        }

    @Test
    fun `v2 zip backup preserves stats, ratings, smart lists, fx, lyrics, settings, queue, wallpaper, and translations`() {
        val srcRoot = tempDir("lucense-bkp-src")
        val dstRoot = tempDir("lucense-bkp-dst")
        val musicDir = File(srcRoot, "Music").apply { mkdirs() }
        val songA = File(musicDir, dotaRemixFilename).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val songB = File(musicDir, "Ievan Polkka.mp3").apply { writeBytes(byteArrayOf(4, 5, 6)) }

        val srcStore = DesktopStore(File(srcRoot, "lucense.db"))
        val srcPrefs = testPrefs("src")
        val srcSettings = DesktopSettings(srcPrefs)
        try {
            srcSettings.accentName = "DRACULA"
            srcSettings.glass = true
            srcSettings.volume = 0.62f
            srcSettings.keepInTray = true
            srcSettings.lastTrack = songA.absolutePath
            srcSettings.lastPosition = 42_000L

            srcStore.insertPlayEvents(
                listOf(
                    PlayEventRow(songA.absolutePath, 1_700_000_000_000L, 195_000L, 22, "CLEAR"),
                    PlayEventRow(songA.absolutePath, 1_700_000_500_000L, 180_000L, 23, "RAIN"),
                    PlayEventRow(songB.absolutePath, 1_700_001_000_000L, 90_000L, 14, null)
                )
            )
            srcStore.setFavourite(songA.absolutePath, true)
            srcStore.setRating(songA.absolutePath, 5)
            val plId = srcStore.createPlaylist("Gym")
            srcStore.addToPlaylist(plId, listOf(songA.absolutePath, songB.absolutePath))
            srcStore.createSmart("Top Rated", "rating:4+")
            srcStore.saveAlbumOrder("album\u0000artist", listOf(songB.absolutePath, songA.absolutePath))
            srcStore.saveFx(songA.absolutePath, "speed=1.1")
            srcStore.saveLyrics(songA.absolutePath, "plain words", "[00:01.00] synced", "LRCLIB")
            srcStore.rememberOriginal(songA.absolutePath, "OrigTitle", "OrigArtist", "OrigAlbum", "2020", "Electronic")
            srcStore.saveCoverUrl(songA.absolutePath, "https://example.com/a.jpg")
            srcStore.saveLevel(songA.absolutePath, -13.5f, 0.91f)
            srcStore.mark(songA.absolutePath, "lyricsCheckedAt")
            srcStore.addLinkedFile(songB.absolutePath)

            File(srcRoot, "wallpaper.img").writeBytes(byteArrayOf(9, 8, 7, 6))
            val trDir = File(srcRoot, "translations").apply { mkdirs() }
            File(trDir, "sample.json").writeText("{\"lines\":[\"hello\"]}")
            DesktopQueueMemory.save(
                listOf(songA.absolutePath, songB.absolutePath),
                listOf(songB.absolutePath, songA.absolutePath),
                File(srcRoot, "last-queue.txt")
            )

            val tracks = listOf(
                DesktopTrack(songA, "Dota Remix", "Basshunter", "Single", 200_000L, 1, 2024, 3L),
                DesktopTrack(songB, "Ievan Polkka", "Loituma", "Folk", 150_000L, 2, 1995, 3L)
            )
            val backupZip = Backup.take(srcStore, srcSettings, tracks, appRoot = srcRoot)
            assertTrue(backupZip.isFile && backupZip.extension == "zip")

            val snapshot = assertNotNull(Backup.read(backupZip))
            assertEquals(2, snapshot.formatVersion)

            val dstStore = DesktopStore(File(dstRoot, "lucense.db"))
            val dstPrefs = testPrefs("dst")
            val dstSettings = DesktopSettings(dstPrefs)
            try {
                val matchPlan = BackupTrackMatcher.matchSnapshot(snapshot, tracks)
                val result = Backup.restore(dstStore, dstSettings, snapshot, matchPlan, appRoot = dstRoot)
                assertTrue(result.settingsRestored)
                assertTrue(result.wallpaperRestored)
                assertTrue(result.missingTracks.isEmpty())

                assertEquals(3, dstStore.playCount())
                assertEquals(465_000L, dstStore.totalListenedMs())
                val top = dstStore.topByListenTime(5)
                assertEquals(songA.absolutePath, top.first().path)
                assertEquals(2, top.first().plays)
                assertEquals(mapOf(22 to 1, 23 to 1, 14 to 1), dstStore.playsByHour())
                assertEquals(mapOf("CLEAR" to 1, "RAIN" to 1), dstStore.playsByWeather())
                assertEquals(setOf(songA.absolutePath), dstStore.favourites())
                assertEquals(mapOf(songA.absolutePath to 5), dstStore.ratings())
                assertEquals(listOf("Gym"), dstStore.playlists().map { it.name })
                assertEquals(listOf("Top Rated"), dstStore.smartPlaylists().map { it.name })
                assertEquals(mapOf("album\u0000artist" to listOf(songB.absolutePath, songA.absolutePath)), dstStore.albumOrders())
                assertEquals("speed=1.1", dstStore.fxFor(songA.absolutePath))
                assertEquals("[00:01.00] synced", dstStore.lyricsFor(songA.absolutePath)?.synced)
                assertEquals("OrigTitle", dstStore.originalFor(songA.absolutePath)?.title)
                assertEquals("https://example.com/a.jpg", dstStore.coverUrl(songA.absolutePath))
                assertEquals(-13.5f to 0.91f, dstStore.levels()[songA.absolutePath])
                assertTrue(dstStore.isMarked(songA.absolutePath, "lyricsCheckedAt"))
                assertTrue(songB.absolutePath in dstStore.linkedFiles())
                assertEquals("DRACULA", dstSettings.accentName)
                assertTrue(dstSettings.glass)
                assertEquals(0.62f, dstSettings.volume, 0.001f)
                assertTrue(dstSettings.keepInTray)
                assertEquals(listOf(9.toByte(), 8, 7, 6), File(dstRoot, "wallpaper.img").readBytes().toList())
                assertTrue(File(dstRoot, "translations/sample.json").isFile)
                val restoredQueue = assertNotNull(DesktopQueueMemory.load(File(dstRoot, "last-queue.txt")))
                assertEquals(listOf(songA.absolutePath, songB.absolutePath), restoredQueue.queuePaths)

                // Restoring the exact same backup a second time must not duplicate plays or playlists.
                Backup.restore(dstStore, dstSettings, snapshot, matchPlan, appRoot = dstRoot)
                assertEquals(3, dstStore.playCount())
                assertEquals(1, dstStore.playlists().size)
            } finally {
                dstStore.close()
                runCatching { dstPrefs.removeNode() }
            }
        } finally {
            srcStore.close()
            runCatching { srcPrefs.removeNode() }
        }
    }

    @Test
    fun `legacy Windows v1 backup auto-matches Linux songs, surfaces missing Most Listened, and relinks user file`() {
        val dir = tempDir("lucense-v1-relink")
        val linuxMusic = File(dir, "Music").apply { mkdirs() }
        val outsideDir = File(dir, "Elsewhere").apply { mkdirs() }

        val matchedFile = File(linuxMusic, dotaRemixFilename).apply { writeBytes(byteArrayOf(1)) }
        val relinkTarget = File(outsideDir, "MaybeRenamed.mp3").apply { writeBytes(byteArrayOf(2)) }

        val v1Backup = File(dir, "backup-win.txt")
        v1Backup.writeText(
            """
            lucense-backup	1
            taken	1796777558584
            fav	G:\songs\Basshunter - Dota ｜ Agartha Remix.mp3
            fav	G:\songs\07 maybe [Musilon] (2).mp3
            play	G:\songs\Basshunter - Dota ｜ Agartha Remix.mp3	5
            play	G:\songs\07 maybe [Musilon] (2).mp3	22
            listen	G:\songs\07 maybe [Musilon] (2).mp3	4400000
            playlist	FavoritesMix
            track	G:\songs\Basshunter - Dota ｜ Agartha Remix.mp3
            track	G:\songs\07 maybe [Musilon] (2).mp3
            setting	accent	CATPPUCCIN_MOCHA
            """.trimIndent()
        )

        val snapshot = assertNotNull(Backup.read(v1Backup))
        val libraryTracks = listOf(
            DesktopTrack(matchedFile, "Dota", "Basshunter", null, 180_000L, null, null, 1L)
        )
        val matchPlan = BackupTrackMatcher.matchSnapshot(snapshot, libraryTracks)
        assertEquals(matchedFile.absolutePath, matchPlan.resolved["G:\\songs\\Basshunter - Dota ｜ Agartha Remix.mp3"])
        assertEquals(1, matchPlan.missing.size)
        val missing = matchPlan.missing.single()
        assertEquals("G:\\songs\\07 maybe [Musilon] (2).mp3", missing.originalPath)
        assertEquals(22, missing.plays)

        val store = DesktopStore(File(dir, "lucense.db"))
        val prefs = testPrefs("v1")
        val settings = DesktopSettings(prefs)
        try {
            // Pre-seed a play on relinkTarget so remapPath also exercises merging into an existing path.
            val id = store.startPlay(relinkTarget.absolutePath, null)
            store.updateListened(id, 45_000L)

            val result = Backup.restore(store, settings, snapshot, matchPlan, appRoot = dir)
            assertEquals("CATPPUCCIN_MOCHA", settings.accentName)
            assertEquals(1, result.missingTracks.size)

            // Even though the v1 backup omitted `listen` for Dota Remix, all 5 plays must qualify (>= 30s).
            assertEquals(5, store.playCountByPath()[matchedFile.absolutePath])
            assertEquals(22, store.playCountByPath()[missing.originalPath])
            assertEquals(missing.originalPath, store.topByListenTime(5).first().path)

            // User locates the missing song manually -> remapPath + addLinkedFile.
            store.remapPath(missing.originalPath, relinkTarget.absolutePath)
            store.addLinkedFile(relinkTarget.absolutePath)

            assertEquals(23, store.playCountByPath()[relinkTarget.absolutePath])
            assertTrue(relinkTarget.absolutePath in store.favourites())
            assertTrue(relinkTarget.absolutePath in store.linkedFiles())
            val pl = store.playlists().single()
            assertEquals(listOf(matchedFile.absolutePath, relinkTarget.absolutePath), store.playlistPaths(pl.id))
            assertEquals(relinkTarget.absolutePath, store.topByListenTime(5).first().path)
        } finally {
            store.close()
            runCatching { prefs.removeNode() }
        }
    }

    @Test
    fun `re-importing Windows v1 backup after unmapped import and healing existing DB never duplicates songs or counts`() {
        val dir = tempDir("lucense-dup-heal")
        val musicDir = File(dir, "Music").apply { mkdirs() }
        val matchedA = File(musicDir, dotaRemixFilename).apply { writeBytes(byteArrayOf(1)) }
        val matchedB = File(musicDir, "vengeance.mp3").apply { writeBytes(byteArrayOf(2)) }
        val matchedC = File(musicDir, "star walkin'.flac").apply { writeBytes(byteArrayOf(3)) }

        val winA = "G:\\songs\\Basshunter - Dota ｜ Agartha Remix.mp3"
        val winB = "G:\\songs\\vengeance.mp3"
        val winC = "G:\\songs\\star walkin'.flac"
        val winMissing = "G:\\songs\\CALL THE DOCTOR.mp3"

        val store = DesktopStore(File(dir, "lucense.db"))
        val prefs = testPrefs("dup-heal")
        val settings = DesktopSettings(prefs)
        try {
            // Simulate an earlier already-duplicated DB:
            // 1) Old unmapped import wrote synthetic batch under G:\ (59 plays of vengeance, 1 of star walkin, 5 of Dota, 71 of CALL THE DOCTOR).
            // 2) Later auto-matched import also wrote 59 synthetic plays under vengeance.mp3 + real 1 play on star walkin'.flac.
            val oldTime = 1_796_781_877_330L
            val newTime = 1_797_208_705_818L
            val events = mutableListOf<PlayEventRow>()
            repeat(5) { i -> events += PlayEventRow(winA, oldTime + i * 10L, 120_000L, 5, null) }
            repeat(59) { i -> events += PlayEventRow(winB, oldTime + 1000L + i * 10L, 82_300L, 5, null) }
            repeat(59) { i -> events += PlayEventRow(matchedB.absolutePath, newTime + i * 1000L, 82_300L, 12, null) }
            events += PlayEventRow(winC, oldTime + 5000L, 256_868L, 5, null)
            events += PlayEventRow(matchedC.absolutePath, newTime + 90_000L, 256_868L, 2, "CLEAR")
            repeat(71) { i -> events += PlayEventRow(winMissing, oldTime + 9000L + i * 10L, 169_100L, 5, null) }
            store.insertPlayEvents(events)

            store.setFavourite(winA, true)
            store.setFavourite(winB, true)
            store.setFavourite(matchedB.absolutePath, true)
            val plId = store.createPlaylist("Mix")
            store.addToPlaylist(plId, listOf(winA, winB, matchedB.absolutePath, winMissing))

            // 1) Reconcile stale DB paths directly against the current library (startup/rescan healing).
            val libTracks = listOf(
                DesktopTrack(matchedA, "Dota", "Basshunter", null, 120_000L, null, null, 1L),
                DesktopTrack(matchedB, "Vengeance", "Artist", null, 82_300L, null, null, 1L),
                DesktopTrack(matchedC, "Star Walkin", "Artist", null, 256_868L, null, null, 1L)
            )
            val stale = store.allReferencedPaths().filter { p -> p != matchedA.absolutePath && p != matchedB.absolutePath && p != matchedC.absolutePath && !File(p).isFile }
            val matched = BackupTrackMatcher.matchPaths(stale, libTracks, store.backupTrackMeta())
                .mapValues { it.value.file.absolutePath }
            store.remapPaths(matched)

            val counts = store.playCountByPath()
            assertEquals(5, counts[matchedA.absolutePath])
            assertEquals(59, counts[matchedB.absolutePath]) // MUST NOT double to 118
            assertEquals(1, counts[matchedC.absolutePath]) // MUST NOT double to 2
            assertEquals(71, counts[winMissing]) // genuinely missing song stays
            assertTrue(winA !in counts && winB !in counts && winC !in counts)
            assertEquals(setOf(matchedA.absolutePath, matchedB.absolutePath), store.favourites())
            assertEquals(listOf(matchedA.absolutePath, matchedB.absolutePath, winMissing), store.playlistPaths(plId))

            // 2) Re-import the exact same Windows v1 backup again — completely idempotent, zero duplicates or linked_files bloat.
            val v1Backup = File(dir, "backup-win.txt")
            v1Backup.writeText(
                """
                lucense-backup	1
                taken	1797215000000
                fav	$winA
                fav	$winB
                play	$winA	5
                play	$winB	59
                listen	$winB	4855700
                play	$winC	1
                listen	$winC	256868
                play	$winMissing	71
                listen	$winMissing	12006384
                playlist	Mix
                track	$winA
                track	$winB
                track	$winMissing
                """.trimIndent()
            )
            val snapshot = assertNotNull(Backup.read(v1Backup))
            val plan = BackupTrackMatcher.matchSnapshot(snapshot, libTracks)
            val existingCanon = libTracks.mapTo(HashSet()) { it.file.canonicalPath }
            val result = Backup.restore(store, settings, snapshot, plan, appRoot = dir, existingLibraryPaths = existingCanon)
            assertTrue(result.autoAddedFiles.isEmpty())
            assertTrue(store.linkedFiles().isEmpty())

            val countsAfter = store.playCountByPath()
            assertEquals(5, countsAfter[matchedA.absolutePath])
            assertEquals(59, countsAfter[matchedB.absolutePath])
            assertEquals(1, countsAfter[matchedC.absolutePath])
            assertEquals(71, countsAfter[winMissing])
            assertEquals(136, store.playCount())
            assertEquals(listOf(matchedA.absolutePath, matchedB.absolutePath, winMissing), store.playlistPaths(plId))
        } finally {
            store.close()
            runCatching { prefs.removeNode() }
        }
    }

    @Test
    fun `cleaned filename and in-app metadata matching avoids variant collisions`() {
        val dir = tempDir("lucense-clean-meta-match")
        val fTrimmed = File(dir, "Lil Nas X - MONTERO (Call Me By Your Name) (trimmed).flac").apply { writeBytes(byteArrayOf(1)) }
        val fDup = File(dir, "YNW Melly - Murder on My Mind (2).mp3").apply { writeBytes(byteArrayOf(2)) }
        val fTelegram = File(dir, "4_5949643072152278066.mp3").apply { writeBytes(byteArrayOf(3)) }
        val fLyric = File(dir, "whatsaheart - sky .mp3").apply { writeBytes(byteArrayOf(4)) }
        val fRemix = File(dir, "DEV - CALL THE DOCTOR REMIX Ft. 6arelyhuman.mp3").apply { writeBytes(byteArrayOf(5)) }
        val fSlowed = File(dir, "Aurora - Runaway (Slowed + Reverb).mp3").apply { writeBytes(byteArrayOf(6)) }

        val lib = listOf(
            DesktopTrack(fTrimmed, "MONTERO (Call Me By Your Name)", "Lil Nas X", null, 137_000L, null, null, 1L),
            DesktopTrack(fDup, "Murder on My Mind", "YNW Melly", null, 268_000L, null, null, 1L),
            DesktopTrack(fTelegram, "Chest Pain (I Love)", "Malcolm Todd", null, 200_000L, null, null, 1L),
            DesktopTrack(fLyric, "sky (falling for you)", "whatsaheart", null, 145_000L, null, null, 1L),
            DesktopTrack(fRemix, "CALL THE DOCTOR REMIX Ft. 6arelyhuman", "DEV", null, 170_000L, null, null, 1L),
            DesktopTrack(fSlowed, "Runaway (Slowed + Reverb)", "Aurora", null, 240_000L, null, null, 1L)
        )

        val stale = listOf(
            "G:\\songs\\Lil Nas X - MONTERO (Call Me By Your Name).flac",
            "G:\\songs\\YNW Melly - Murder On My Mind.mp3",
            "G:\\songs\\Malcolm Todd - Chest Pain (I Love) (Official Visualizer).mp3",
            "G:\\songs\\whatsaheart - sky (falling for you) (LYRIC VIDEO).mp3",
            "G:\\songs\\CALL THE DOCTOR.mp3",
            "G:\\songs\\Aurora - Runaway.mp3"
        )

        val matched = BackupTrackMatcher.matchPaths(stale, lib)
        assertEquals(fTrimmed.absolutePath, matched[stale[0]]?.file?.absolutePath)
        assertEquals(fDup.absolutePath, matched[stale[1]]?.file?.absolutePath)
        assertEquals(fTelegram.absolutePath, matched[stale[2]]?.file?.absolutePath)
        assertEquals(fLyric.absolutePath, matched[stale[3]]?.file?.absolutePath)
        assertTrue(stale[4] !in matched, "Original track must not match a Remix variant")
        assertTrue(stale[5] !in matched, "Original track must not match a Slowed + Reverb variant")
    }

    @Test
    fun `stats topByListenTime returns all songs and removing missing track clears stats and metadata`() {
        val dir = tempDir("lucense-stats-full-delete")
        val store = DesktopStore(File(dir, "lucense.db"))
        try {
            val missingPath = "G:\\songs\\Removed Track.mp3"
            val events = mutableListOf<PlayEventRow>()
            for (i in 1..20) {
                val p = if (i == 1) missingPath else "G:\\songs\\Track $i.mp3"
                events += PlayEventRow(p, 1_797_000_000_000L + i * 1000L, (300_000L - i * 5_000L), 12, null)
            }
            store.insertPlayEvents(events)
            store.setFavourite(missingPath, true)
            val plId = store.createPlaylist("KeepMix")
            store.addToPlaylist(plId, listOf(missingPath, "G:\\songs\\Track 2.mp3"))
            store.saveAlbumOrder("Alb\u0000Art", listOf(missingPath, "G:\\songs\\Track 2.mp3"))
            store.saveAlbumOrder("OnlyMissing\u0000Art", listOf(missingPath))
            store.saveBackupTrackMeta(
                listOf(com.exo.musicplayer.desktop.data.BackupTrackMeta(missingPath, "Removed Track", "Nobody", null, 120_000L))
            )

            val allTop = store.topByListenTime(0)
            assertEquals(20, allTop.size)
            assertEquals(missingPath, allTop.first().path)

            store.forgetPaths(listOf(missingPath))
            val afterDelete = store.topByListenTime(0)
            assertEquals(19, afterDelete.size)
            assertTrue(afterDelete.none { it.path == missingPath })
            assertEquals(19, store.playCount())
            assertTrue(missingPath !in store.favourites())
            assertEquals(listOf("G:\\songs\\Track 2.mp3"), store.playlistPaths(plId))
            assertTrue(missingPath !in store.backupTrackMeta())
            assertEquals(listOf("G:\\songs\\Track 2.mp3"), store.albumOrders()["Alb\u0000Art"])
            assertTrue("OnlyMissing\u0000Art" !in store.albumOrders())
        } finally {
            store.close()
        }
    }

    @Test
    fun `metadata title fallback refuses cross-artist mismatches and settings restore protects local paths`() {
        val dir = tempDir("lucense-audit-regressions")
        val homeOtherArtist = File(dir, "ArtistB - Home.mp3").apply { writeBytes(byteArrayOf(1)) }
        val lib = listOf(
            DesktopTrack(homeOtherArtist, "Home", "ArtistB", null, 180_000L, null, null, 1L)
        )
        val stalePath = "G:\\songs\\Home.mp3"
        val meta = mapOf(
            stalePath to com.exo.musicplayer.desktop.data.BackupTrackMeta(
                path = stalePath,
                title = "Home",
                artist = "ArtistA",
                album = null,
                durationMs = 180_000L
            )
        )
        val matched = BackupTrackMatcher.matchPaths(listOf(stalePath), lib, meta)
        assertTrue(stalePath !in matched, "Title-only fallback must not match a track by a different artist")

        val prefs = testPrefs("restore-safety")
        val settings = DesktopSettings(prefs)
        try {
            val localTrack = File(dir, "local.mp3").apply { writeBytes(byteArrayOf(2)) }
            settings.lastTrack = localTrack.absolutePath
            settings.lastPosition = 42_000L
            val beforeDownloadDir = settings.downloadDir

            settings.restoreAll(
                mapOf(
                    "last_track" to "G:\\songs\\NonExistent.mp3",
                    "last_position" to "999999",
                    "download_dir" to "/nonexistent-top-level-dir-from-other-os"
                )
            )
            assertEquals(localTrack.absolutePath, settings.lastTrack)
            assertEquals(42_000L, settings.lastPosition, "Unmapped last_track must not clobber local last_position")
            assertEquals(beforeDownloadDir, settings.downloadDir)
        } finally {
            runCatching { prefs.removeNode() }
        }
    }

    @Test
    fun `remapPath merges single real noon play with synthetic v1 cluster instead of treating it as synthetic`() {
        val dir = tempDir("lucense-remap-noon")
        val oldPath = "G:\\songs\\07 maybe [Musilon] (2).mp3"
        val relinkTarget = File(dir, "MaybeRenamed.mp3").apply { writeBytes(byteArrayOf(1)) }
        val store = DesktopStore(File(dir, "lucense.db"))
        try {
            val baseTime = 1_797_208_705_000L
            val events = mutableListOf<PlayEventRow>()
            events += PlayEventRow(relinkTarget.absolutePath, baseTime + 60_000L, 45_000L, 12, null)
            repeat(22) { i ->
                events += PlayEventRow(oldPath, baseTime - i * 1_000L, 200_000L, 12, null)
            }
            store.insertPlayEvents(events)

            store.remapPath(oldPath, relinkTarget.absolutePath)

            assertEquals(23, store.playCountByPath()[relinkTarget.absolutePath])
            assertTrue(oldPath !in store.playCountByPath())
        } finally {
            store.close()
        }
    }
}
