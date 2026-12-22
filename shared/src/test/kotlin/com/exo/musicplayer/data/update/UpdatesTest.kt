package com.exo.musicplayer.data.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdatesTest {

    @Test
    fun `parseDetailed skips drafts, includes prereleases, and extracts sha256 digest and size`() {
        val digestHex = "a".repeat(64)
        val json = """
            [
              {
                "tag_name": "v1.65.0",
                "draft": true,
                "prerelease": false,
                "html_url": "https://github.com/Ethan-Lucent/Lucense/releases/tag/v1.65.0",
                "body": "Should be ignored",
                "assets": []
              },
              {
                "tag_name": "v1.64.1",
                "draft": false,
                "prerelease": true,
                "html_url": "https://github.com/Ethan-Lucent/Lucense/releases/tag/v1.64.1",
                "body": "Android in-app updater",
                "assets": [
                  {
                    "name": "lucense-arm64-v8a-release.apk",
                    "browser_download_url": "https://github.com/Ethan-Lucent/Lucense/releases/download/v1.64.1/lucense-arm64-v8a-release.apk",
                    "size": 58555438,
                    "digest": "sha256:$digestHex"
                  },
                  {
                    "name": "lucense-universal-release.apk",
                    "browser_download_url": "https://github.com/Ethan-Lucent/Lucense/releases/download/v1.64.1/lucense-universal-release.apk",
                    "size": 203941909,
                    "digest": "invalid"
                  }
                ]
              }
            ]
        """.trimIndent()

        val release = assertNotNull(Updates.parseDetailed(json))
        assertEquals("1.64.1", release.version)
        assertEquals("https://github.com/Ethan-Lucent/Lucense/releases/tag/v1.64.1", release.url)
        assertEquals("Android in-app updater", release.notes)
        assertEquals(2, release.assets.size)
        assertEquals("lucense-arm64-v8a-release.apk", release.assets[0].name)
        assertEquals(58555438L, release.assets[0].size)
        assertEquals(digestHex, release.assets[0].sha256)
        assertNull(release.assets[1].sha256)
    }

    @Test
    fun `selectAndroidApk matches primary ABI, falls back to universal, and never picks wrong ABI`() {
        val arm64 = Updates.Asset("lucense-arm64-v8a-release.apk", "https://example.com/arm64.apk", 50, null)
        val arm32 = Updates.Asset("lucense-armeabi-v7a-release.apk", "https://example.com/arm32.apk", 45, null)
        val x86_64 = Updates.Asset("lucense-x86_64-release.apk", "https://example.com/x64.apk", 55, null)
        val universal = Updates.Asset("lucense-universal-release.apk", "https://example.com/uni.apk", 190, null)
        val windows = Updates.Asset("Lucense-1.64.1-Setup.exe", "https://example.com/win.exe", 200, null)

        val all = listOf(windows, universal, x86_64, arm32, arm64)

        assertEquals(arm64, Updates.selectAndroidApk(all, listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(arm32, Updates.selectAndroidApk(all, listOf("armeabi-v7a", "armeabi")))
        assertEquals(universal, Updates.selectAndroidApk(all, listOf("riscv64")))

        val wrongAbisOnly = listOf(windows, arm64, x86_64)
        assertNull(Updates.selectAndroidApk(wrongAbisOnly, listOf("armeabi-v7a")))
    }

    @Test
    fun `isNewer compares dotted numeric segments`() {
        assertTrue(Updates.isNewer("1.64.1", "1.64.0"))
        assertTrue(Updates.isNewer("1.100.0", "1.99.9"))
        assertFalse(Updates.isNewer("1.64.0", "1.64.0"))
        assertFalse(Updates.isNewer("1.63.9", "1.64.0"))
    }

    @Test
    fun `parseSha256Sums parses standard and binary lines and skips comments`() {
        val h1 = "1".repeat(64)
        val h2 = "a".repeat(64)
        val text = """
            # comment line
            
            $h1  lucense-arm64-v8a-release.apk
            $h2 *out/Lucense-Universal-Release.apk
            not-a-valid-line
        """.trimIndent()
        val parsed = Updates.parseSha256Sums(text)
        assertEquals(2, parsed.size)
        assertEquals(h1, parsed["lucense-arm64-v8a-release.apk"])
        assertEquals(h2, parsed["lucense-universal-release.apk"])
    }

    @Test
    fun `findAndroidChecksumsAsset prefers android sums over generic sums`() {
        val generic = Updates.Asset("SHA256SUMS", "https://example.com/SHA256SUMS", 10, null)
        val androidTxt = Updates.Asset("SHA256SUMS-android.txt", "https://example.com/SHA256SUMS-android.txt", 10, null)
        val android = Updates.Asset("SHA256SUMS-android", "https://example.com/SHA256SUMS-android", 10, null)
        assertEquals(android, Updates.findAndroidChecksumsAsset(listOf(generic, androidTxt, android)))
        assertEquals(androidTxt, Updates.findAndroidChecksumsAsset(listOf(generic, androidTxt)))
        assertEquals(generic, Updates.findAndroidChecksumsAsset(listOf(generic)))
        assertNull(Updates.findAndroidChecksumsAsset(emptyList()))
    }
}
