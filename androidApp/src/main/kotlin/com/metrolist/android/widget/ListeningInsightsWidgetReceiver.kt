/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import com.metrolist.android.App
import com.metrolist.android.MainActivity
import com.metrolist.android.R
import com.metrolist.android.utils.launchAsync
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.knownPlayTimeMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber
import java.time.LocalDate

class ListeningInsightsWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        refresh(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        refresh(context)
    }

    private fun refresh(context: Context) {
        launchAsync {
            try {
                (context.applicationContext as App).startup.await()
                ListeningInsightsWidgets.update(context)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.e(error, "Failed to refresh listening insights widget")
            }
        }
    }
}

object ListeningInsightsWidgets : KoinComponent {
    private val database: MusicDatabase by inject()

    suspend fun update(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, ListeningInsightsWidgetReceiver::class.java))
        if (ids.isEmpty()) return

        val stats =
            withContext(Dispatchers.IO) {
                val events = database.dao().events().first()
                val today = LocalDate.now()
                val weekStart = today.minusDays(6)

                var todayPlays = 0
                var todayMs = 0L
                val weekTracks = mutableMapOf<String, Pair<String, Int>>()
                val weekArtists = mutableMapOf<String, Int>()

                events.forEach { entry ->
                    val ts = entry.event.timestamp
                    val date = LocalDate.of(ts.year, ts.month.ordinal + 1, ts.dayOfMonth)
                    if (date == today) {
                        todayPlays++
                        todayMs += entry.event.knownPlayTimeMs
                    }
                    if (!date.isBefore(weekStart)) {
                        val title = entry.song.title
                        val current = weekTracks[entry.song.id]
                        weekTracks[entry.song.id] = title to ((current?.second ?: 0) + 1)
                        entry.song.orderedArtists.forEach { artist ->
                            weekArtists[artist.name] = (weekArtists[artist.name] ?: 0) + 1
                        }
                    }
                }

                val topTrack = weekTracks.values.maxByOrNull { it.second }?.let { "${it.first} (${it.second})" }
                val topArtist = weekArtists.maxByOrNull { it.value }?.let { "${it.key} (${it.value})" }
                val todayMin = (todayMs / 60_000L).coerceAtLeast(0L)
                Triple("$todayPlays plays · ${todayMin}m today", topTrack, topArtist)
            }

        val launchIntent =
            Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_STATISTICS
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                9104,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        ids.forEach { widgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_listening_insights)
            views.setTextViewText(R.id.widget_insights_today_summary, stats.first)
            views.setTextViewText(
                R.id.widget_insights_top_track,
                "Top track (7d): ${stats.second ?: "--"}",
            )
            views.setTextViewText(
                R.id.widget_insights_top_artist,
                "Top artist (7d): ${stats.third ?: "--"}",
            )
            views.setOnClickPendingIntent(R.id.widget_insights_root, pendingIntent)
            manager.updateAppWidget(widgetId, views)
        }
    }
}
