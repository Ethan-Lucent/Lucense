package com.exo.musicplayer.desktop.system.macos

import com.exo.musicplayer.desktop.system.Platform
import kotlin.concurrent.thread

/**
 * Native macOS "Now Playing" notifications (`UserNotifications.framework`).
 *
 * Replaces the previous song's banner in place and attaches album artwork when
 * available, without interrupting playback with a notification sound.
 */
class MacNotifications {

    /** Shows [title] by [artist], with the local cover image at [coverPath] if given. */
    fun show(title: String, artist: String?, coverPath: String?) {
        if (!Platform.isMac) return
        val lib = MacNativeBridge.get() ?: return
        thread(name = "lucense-mac-notify", isDaemon = true) {
            runCatching {
                lib.lucense_mac_notify_show(title, artist.orEmpty(), coverPath?.takeIf { it.isNotBlank() })
            }
        }
    }
}
