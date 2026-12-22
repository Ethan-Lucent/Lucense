package com.exo.musicplayer.ui.discover

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.exo.musicplayer.data.discover.DiscoverBrowser
import com.exo.musicplayer.data.discover.Discovery
import com.exo.musicplayer.data.discover.LibrarySong
import com.exo.musicplayer.data.discover.YouTubeForYou
import com.exo.musicplayer.data.download.YtDlpDownloader
import com.exo.musicplayer.musicApp
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.io.File

/**
 * Keeps Discover's pages across a rotation and hands them the library.
 *
 * The browsing itself is [DiscoverBrowser], and "Your YouTube" is [YouTubeForYou];
 * Windows runs both too.
 */
@OptIn(FlowPreview::class)
class DiscoverViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application.musicApp
    private val prefs = app.prefs
    private val discovery = Discovery(File(application.cacheDir, "discover"))
    private val downloader get() = app.downloader

    val browser = DiscoverBrowser(viewModelScope, discovery)

    val forYou = YouTubeForYou(
        scope = viewModelScope,
        discovery = discovery,
        signedIn = { application.musicApp.youtubeCookies.signedIn.value },
        read = { downloader.homeFeed(YouTubeForYou.LIMIT) },
        readMix = { downloader.mix(it) }
    )

    init {
        browser.setSafeguard(prefs.discoverArtistSafeguard.value, prefs.discoverHiddenArtists.value)
        viewModelScope.launch {
            combine(prefs.discoverArtistSafeguard, prefs.discoverHiddenArtists) { safeguard, hidden ->
                safeguard to hidden
            }.collect { (safeguard, hidden) ->
                browser.setSafeguard(safeguard, hidden)
            }
        }
        viewModelScope.launch {
            // The library changes a song at a time during an import; Discover
            // is told once it has settled.
            application.musicApp.library.observeAllTracks().debounce(600).collect { tracks ->
                browser.setLibrary(tracks.map { LibrarySong(it.title, it.artist, it.genre) })
            }
        }
    }

    fun setSafeguardEnabled(enabled: Boolean) {
        prefs.setDiscoverArtistSafeguard(enabled)
    }

    fun hideArtistFromFresh(artistId: Long?, artistName: String) {
        browser.hideArtistFromFresh(artistId, artistName)
        prefs.hideDiscoverArtist(Discovery.hiddenKey(artistId, artistName))
    }
}
