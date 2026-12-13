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

    @Test
    fun `v2 zip backup preserves stats, ratings, smart lists, fx, lyrics, settings, queue, wallpaper, and translations`() {
        val srcRoot = tempDir("lucense-bkp-src")
        val dstRoot = tempDir("lucense-bkp-dst")
        val musicDir = File(srcRoot, "Music").apply { mkdirs() }
        val songA = File(musicDir, "Basshunter - Dota | Agartha Remix.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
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

        val matchedFile = File(linuxMusic, "Basshunter - Dota | Agartha Remix.mp3").apply { writeBytes(byteArrayOf(1)) }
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
}
