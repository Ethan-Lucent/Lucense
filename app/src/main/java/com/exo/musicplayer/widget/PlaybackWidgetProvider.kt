package com.exo.musicplayer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.RemoteViews
import com.exo.musicplayer.MainActivity
import com.exo.musicplayer.R
import com.exo.musicplayer.musicApp
import java.io.File

/**
 * Home screen playback widget showing the current song, artwork, and
 * Previous / Play-Pause / Next controls. Zero overhead when no widget is placed.
 */
class PlaybackWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = buildViews(context, lastTitle, lastArtist, lastArtPath, lastPlaying)
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val playback = context.musicApp.playback
        when (intent.action) {
            ACTION_PLAY_PAUSE -> {
                playback.connect()
                playback.togglePlayPause()
            }
            ACTION_NEXT -> {
                playback.connect()
                playback.next()
            }
            ACTION_PREV -> {
                playback.connect()
                playback.previous()
            }
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.exo.musicplayer.widget.PLAY_PAUSE"
        const val ACTION_NEXT = "com.exo.musicplayer.widget.NEXT"
        const val ACTION_PREV = "com.exo.musicplayer.widget.PREV"

        @Volatile private var lastTitle: String? = null
        @Volatile private var lastArtist: String? = null
        @Volatile private var lastArtPath: String? = null
        @Volatile private var lastPlaying: Boolean = false

        fun update(
            context: Context,
            title: String?,
            artist: String?,
            artPath: String?,
            isPlaying: Boolean
        ) {
            lastTitle = title
            lastArtist = artist
            lastArtPath = artPath
            lastPlaying = isPlaying

            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, PlaybackWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return

            val views = buildViews(context, title, artist, artPath, isPlaying)
            for (id in ids) {
                manager.updateAppWidget(id, views)
            }
        }

        private fun buildViews(
            context: Context,
            title: String?,
            artist: String?,
            artPath: String?,
            isPlaying: Boolean
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_playback)
            views.setTextViewText(R.id.widget_title, title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.app_name))
            views.setTextViewText(R.id.widget_artist, artist?.takeIf { it.isNotBlank() } ?: "Tap to open player")
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )

            val art = decodeSmallArt(artPath)
            if (art != null) {
                views.setImageViewBitmap(R.id.widget_art, art)
            } else {
                views.setImageViewResource(R.id.widget_art, R.mipmap.ic_launcher)
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_player", true)
            }
            val openPending = PendingIntent.getActivity(
                context, 100, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)
            views.setOnClickPendingIntent(R.id.widget_prev, actionIntent(context, ACTION_PREV, 101))
            views.setOnClickPendingIntent(R.id.widget_play_pause, actionIntent(context, ACTION_PLAY_PAUSE, 102))
            views.setOnClickPendingIntent(R.id.widget_next, actionIntent(context, ACTION_NEXT, 103))
            return views
        }

        private fun actionIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, PlaybackWidgetProvider::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context, reqCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun decodeSmallArt(path: String?): Bitmap? {
            if (path.isNullOrBlank()) return null
            val file = File(path)
            if (!file.isFile) return null
            return runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 192 || bounds.outHeight / sample > 192) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }.getOrNull()
        }
    }
}
