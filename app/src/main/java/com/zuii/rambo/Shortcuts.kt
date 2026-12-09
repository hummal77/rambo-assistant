package com.zuii.rambo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews

/** Home-screen widget: one tap to talk to Rambo. */
class RamboWidget : AppWidgetProvider() {
    companion object {
        fun refresh(c: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(c)
                val ids = mgr.getAppWidgetIds(android.content.ComponentName(c, RamboWidget::class.java))
                if (ids.isNotEmpty()) RamboWidget().onUpdate(c, mgr, ids)
            } catch (_: Exception) {}
        }
    }

    override fun onUpdate(c: Context, mgr: AppWidgetManager, ids: IntArray) {
        val talk = PendingIntent.getActivity(
            c, 7001,
            Intent(c, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        for (id in ids) {
            val v = RemoteViews(c.packageName, R.layout.widget_rambo)
            v.setOnClickPendingIntent(R.id.widget_root, talk)
            val next = Feeds.nextPrayer(c)
            v.setTextViewText(
                R.id.widget_sub,
                if (next != null) "Tap to talk  ·  ${next.name} ${Feeds.fmt12(next.hhmm)}" else "Tap to talk"
            )
            mgr.updateAppWidget(id, v)
        }
    }
}

/** Quick Settings tile (pull down the notification bar): tap to talk to Rambo. */
class RamboTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let {
            it.state = if (WakeWordService.instance != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) it.subtitle = if (WakeWordService.instance != null) "Listening" else "Tap to talk"
            it.updateTile()
        }
    }

    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        val i = Intent(this, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 7002, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            startActivityAndCollapse(i)
        }
    }
}
