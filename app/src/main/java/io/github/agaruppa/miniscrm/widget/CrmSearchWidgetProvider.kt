package io.github.agaruppa.miniscrm.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import io.github.agaruppa.miniscrm.R
import io.github.agaruppa.miniscrm.ui.MainActivity

/**
 * Однострочный виджет поиска Minis CRM для карусели Minis Launcher.
 */
class CrmSearchWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            updateOne(context, appWidgetManager, id, null)
        }
    }

    companion object {
        const val ACTION_QUICK_SEARCH = "io.github.agaruppa.miniscrm.ACTION_QUICK_SEARCH"

        fun updateAll(context: Context, objectsCount: Int? = null) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, CrmSearchWidgetProvider::class.java))
            for (id in ids) {
                updateOne(context, mgr, id, objectsCount)
            }
        }

        private fun updateOne(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            objectsCount: Int?,
        ) {
            val rv = RemoteViews(context.packageName, R.layout.widget_search)
            val hint = if (objectsCount != null && objectsCount > 0) {
                "Поиск в Minis CRM ($objectsCount объ.)…"
            } else {
                context.getString(R.string.widget_hint)
            }
            rv.setTextViewText(R.id.widget_search_hint, hint)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_QUICK_SEARCH
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                widgetId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            rv.setOnClickPendingIntent(R.id.widget_search_root, pi)
            mgr.updateAppWidget(widgetId, rv)
        }
    }
}
