package com.nexus.music

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.os.Bundle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import java.util.concurrent.Executor

class MusicWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        updateWidgets(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_TOGGLE && intent.action != ACTION_NEXT) return
        // The controller connects asynchronously: keep the process alive
        // until the listener runs, or the tap can be lost to process death.
        val pendingResult = goAsync()
        val future = try {
            MediaController.Builder(
                context,
                SessionToken(context, ComponentName(context, "com.nexus.music.MusicPlaybackService"))
            ).buildAsync()
        } catch (e: Exception) {
            pendingResult.finish()
            return
        }
        future.addListener({
            try {
                val controller = future.get()
                when (intent.action) {
                    ACTION_TOGGLE -> if (controller.isPlaying) controller.pause() else controller.play()
                    ACTION_NEXT -> {
                        val commandFuture = runCatching {
                            controller.sendCustomCommand(SessionCommand(WIDGET_NEXT_COMMAND, Bundle()), Bundle())
                        }.getOrNull()
                        val commandFailed = commandFuture == null ||
                            (commandFuture.isDone && runCatching { commandFuture.get() }.isFailure)
                        if (commandFailed && controller.hasNextMediaItem()) controller.seekToNextMediaItem()
                    }
                }
                updateWidgets(context)
            } catch (e: Exception) {
                // Best effort: a failed widget tap must never crash the process.
            } finally {
                // Release even when future.get() throws, not only on success.
                MediaController.releaseFuture(future)
                pendingResult.finish()
            }
        }, Executor { command -> command.run() })
    }

    companion object {
        const val ACTION_TOGGLE = "com.nexus.music.widget.TOGGLE"
        const val ACTION_NEXT = "com.nexus.music.widget.NEXT"

        fun updateWidgets(
            context: Context,
            title: String? = null,
            artist: String? = null,
            playing: Boolean? = null
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MusicWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.music_widget)
            views.setTextViewText(R.id.widget_title, title?.takeIf { it.isNotBlank() } ?: "Nexus Music")
            views.setTextViewText(R.id.widget_artist, artist?.takeIf { it.isNotBlank() } ?: "Sua música, em um só lugar")
            views.setTextViewText(R.id.widget_play, if (playing == true) "Ⅱ" else "▶")
            views.setOnClickPendingIntent(R.id.widget_play, actionIntent(context, ACTION_TOGGLE, 1))
            views.setOnClickPendingIntent(R.id.widget_next, actionIntent(context, ACTION_NEXT, 2))
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, MusicWidgetProvider::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
