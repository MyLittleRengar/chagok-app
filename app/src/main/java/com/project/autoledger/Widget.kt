package com.project.autoledger

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SpendWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WidgetUpdater.refresh(context)
            } finally {
                pending.finish()
            }
        }
    }
}

object WidgetUpdater {
    suspend fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        val mgr = AppWidgetManager.getInstance(app)
        val ids = mgr.getAppWidgetIds(ComponentName(app, SpendWidget::class.java))
        if (ids.isEmpty()) return

        val db = AppDb.get(app)
        val ym = YM.now()
        val txs = db.txDao().between(ym.start(), ym.end())
        val expense = txs.filter { it.type == "expense" }.sumOf { it.amount }
        val budget = db.budgetDao().list().firstOrNull { it.key == "total" }?.amount ?: 0L
        val hidden = AppLock.enabled(app)

        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            app, 10,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            flags
        )
        val add = PendingIntent.getActivity(
            app, 11,
            Intent(app, QuickAddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags
        )

        val views = RemoteViews(app.packageName, R.layout.widget_spend)
        views.setTextViewText(R.id.w_title, "${ym.m + 1}월 지출")
        views.setTextViewText(R.id.w_amount, if (hidden) "••••••원" else won(expense))
        views.setTextViewText(
            R.id.w_sub,
            when {
                hidden -> "앱 잠금 사용 중이라 금액을 가렸어요"
                budget > 0 -> "예산 ${won(budget)} 중 ${expense * 100 / budget}%"
                else -> "${txs.size}건"
            }
        )
        views.setOnClickPendingIntent(R.id.w_root, open)
        views.setOnClickPendingIntent(R.id.w_add, add)
        mgr.updateAppWidget(ids, views)
    }
}