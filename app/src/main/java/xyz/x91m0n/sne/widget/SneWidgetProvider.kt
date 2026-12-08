package xyz.x91m0n.sne.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import xyz.x91m0n.sne.MainActivity
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.data.AppRepository
import xyz.x91m0n.sne.geo.NfcSwitchWorker
import xyz.x91m0n.sne.util.LocaleHelper

class SneWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) updateSingleWidget(context, appWidgetManager, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val repo = AppRepository.getInstance(context)
        val ctx = LocaleHelper.localizedContext(context, repo.settings.value.language)
        when (intent.action) {
            ACTION_NEXT_CARD -> {
                val next = repo.getNextCardInCycle() ?: return
                enqueueWorker(
                    context,
                    Data.Builder()
                        .putString(NfcSwitchWorker.KEY_CARD_ID, next.id)
                        .putString(NfcSwitchWorker.KEY_REASON, ctx.getString(R.string.widget_reason_swap))
                        .putBoolean(NfcSwitchWorker.KEY_BYPASS_DEBOUNCE, true)
                        .build()
                )
            }
            ACTION_STOP_EMU -> {
                enqueueWorker(
                    context,
                    Data.Builder()
                        .putBoolean(NfcSwitchWorker.KEY_RESTORE_STOCK, true)
                        .putString(NfcSwitchWorker.KEY_REASON, ctx.getString(R.string.widget_reason_stop))
                        .putBoolean(NfcSwitchWorker.KEY_BYPASS_DEBOUNCE, true)
                        .build()
                )
            }
        }
    }

    private fun enqueueWorker(context: Context, input: Data) {
        val req = OneTimeWorkRequestBuilder<NfcSwitchWorker>()
            .setInputData(input)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("widget_nfc_switch", ExistingWorkPolicy.REPLACE, req)
    }

    companion object {
        const val ACTION_NEXT_CARD = "xyz.x91m0n.sne.ACTION_NEXT_CARD"
        const val ACTION_STOP_EMU = "xyz.x91m0n.sne.ACTION_STOP_EMU"

        fun updateAllWidgets(context: Context) {
            val mgr = AppWidgetManager.getInstance(context.applicationContext)
            val ids = mgr.getAppWidgetIds(ComponentName(context.applicationContext, SneWidgetProvider::class.java))
            for (id in ids) updateSingleWidget(context.applicationContext, mgr, id)
        }

        private fun updateSingleWidget(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            val repo = AppRepository.getInstance(context)
            val ctx = LocaleHelper.localizedContext(context, repo.settings.value.language)
            val active = repo.getActiveCard()
            val views = RemoteViews(context.packageName, R.layout.widget_sne)

            views.setTextViewText(R.id.widget_btn_stop, ctx.getString(R.string.widget_stop))
            views.setTextViewText(R.id.widget_btn_next, ctx.getString(R.string.widget_swap))

            if (active != null) {
                views.setTextViewText(R.id.widget_title, active.name.uppercase())
                views.setTextViewText(R.id.widget_uid, "UID // ${active.formattedUid()}")
                views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_active)
            } else {
                views.setTextViewText(R.id.widget_title, ctx.getString(R.string.widget_stock_title))
                views.setTextViewText(R.id.widget_uid, ctx.getString(R.string.widget_uid_random))
                views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_idle)
            }

            val openPi = PendingIntent.getActivity(context, 1001, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, openPi)

            val nextPi = PendingIntent.getBroadcast(context, 1002, Intent(context, SneWidgetProvider::class.java).apply { action = ACTION_NEXT_CARD }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_btn_next, nextPi)

            val stopPi = PendingIntent.getBroadcast(context, 1003, Intent(context, SneWidgetProvider::class.java).apply { action = ACTION_STOP_EMU }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_btn_stop, stopPi)

            mgr.updateAppWidget(widgetId, views)
        }
    }
}
