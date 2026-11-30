package com.project.autoledger

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

abstract class RefreshWidget : AppWidgetProvider() {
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

class SpendWidget : RefreshWidget()
class TodayWidget : RefreshWidget()
class BudgetWidget : RefreshWidget()

object WidgetUpdater {
    suspend fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        val mgr = AppWidgetManager.getInstance(app)
        fun ids(c: Class<*>) = mgr.getAppWidgetIds(ComponentName(app, c))
        val spendIds = ids(SpendWidget::class.java)
        val todayIds = ids(TodayWidget::class.java)
        val budgetIds = ids(BudgetWidget::class.java)
        if (spendIds.isEmpty() && todayIds.isEmpty() && budgetIds.isEmpty()) return

        val db = AppDb.get(app)
        val ym = YM.now()
        val now = System.currentTimeMillis()
        val txs = db.txDao().between(ym.start(), ym.end()).filter { it.type != "transfer" }
        val expense = txs.filter { it.type == "expense" }.sumOf { it.amount }
        val budgets = db.budgetDao().list()
        val total = budgets.firstOrNull { it.key == "total" }?.amount ?: 0L
        val hidden = AppLock.enabled(app) || MaskPref.on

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

        // 이번 달 지출 위젯
        if (spendIds.isNotEmpty()) {
            val v = RemoteViews(app.packageName, R.layout.widget_spend)
            v.setTextViewText(R.id.w_title, "${ym.m + 1}월 지출")
            v.setTextViewText(R.id.w_amount, if (hidden) "••••••원" else won(expense))
            v.setTextViewText(
                R.id.w_sub,
                when {
                    hidden -> "앱 잠금 사용 중이라 금액을 가렸어요"
                    total > 0 -> "예산 ${won(total)} 중 ${expense * 100 / total}%"
                    else -> "${txs.size}건"
                }
            )
            v.setOnClickPendingIntent(R.id.w_root, open)
            v.setOnClickPendingIntent(R.id.w_add, add)
            mgr.updateAppWidget(spendIds, v)
        }

        // 오늘 위젯
        if (todayIds.isNotEmpty()) {
            val todayStart = startOfDay(now)
            val todaySpent = txs.filter { it.type == "expense" && it.occurredAt >= todayStart }.sumOf { it.amount }
            val leftDays = (ym.daysIn() - dayIdx(now, ym.start())).coerceAtLeast(1)
            val perDay = if (total > 0) (total - (expense - todaySpent)) / leftDays else 0L
            val left = perDay - todaySpent

            val v = RemoteViews(app.packageName, R.layout.widget_today)
            v.setTextViewText(R.id.t_title, "오늘 지출")
            v.setTextViewText(R.id.t_amount, if (hidden) "••••원" else won(todaySpent))
            v.setTextViewText(
                R.id.t_sub,
                when {
                    hidden -> "앱 잠금 사용 중"
                    total <= 0 -> "예산을 정하면 남은 금액을 알려요"
                    perDay <= 0 -> "이번 달 예산을 모두 사용했어요"
                    left >= 0 -> "오늘 ${won(left)} 남음"
                    else -> "${won(-left)} 초과"
                }
            )
            v.setOnClickPendingIntent(R.id.t_root, open)
            mgr.updateAppWidget(todayIds, v)
        }

        // 카테고리 예산 위젯
        if (budgetIds.isNotEmpty()) {
            val cats = db.catDao().list()
            val byCat = HashMap<String, Long>()
            for (t in txs) {
                if (t.type != "expense") continue
                t.categoryId?.let { byCat[it] = (byCat[it] ?: 0L) + t.amount }
            }
            val rows = budgets.filter { it.key != "total" && it.amount > 0 }
                .mapNotNull { b ->
                    val c = cats.firstOrNull { it.id == b.key } ?: return@mapNotNull null
                    Triple(c, byCat[b.key] ?: 0L, b.amount)
                }
                .sortedByDescending { it.second.toDouble() / it.third }
                .take(3)

            val v = RemoteViews(app.packageName, R.layout.widget_budget)
            v.setTextViewText(R.id.b_title, "${ym.m + 1}월 카테고리 예산")
            v.setTextViewText(
                R.id.b_sub,
                when {
                    rows.isEmpty() -> "카테고리 예산을 정하면 여기에 보여줘요"
                    hidden -> "앱 잠금 사용 중이라 금액을 가렸어요"
                    total > 0 -> "전체 ${won(expense)} / ${won(total)}"
                    else -> "전체 ${won(expense)}"
                }
            )
            val rowIds = intArrayOf(R.id.b_row1, R.id.b_row2, R.id.b_row3)
            val nameIds = intArrayOf(R.id.b_name1, R.id.b_name2, R.id.b_name3)
            val pctIds = intArrayOf(R.id.b_pct1, R.id.b_pct2, R.id.b_pct3)
            val barIds = intArrayOf(R.id.b_bar1, R.id.b_bar2, R.id.b_bar3)
            for (i in 0..2) {
                val r = rows.getOrNull(i)
                if (r == null) {
                    v.setViewVisibility(rowIds[i], View.GONE)
                } else {
                    val pct = (r.second * 100 / r.third).toInt()
                    v.setViewVisibility(rowIds[i], View.VISIBLE)
                    v.setTextViewText(nameIds[i], "${emojiOf(r.first.name)} ${r.first.name}")
                    v.setTextViewText(pctIds[i], "$pct%")
                    v.setProgressBar(barIds[i], 100, pct.coerceAtMost(100), false)
                }
            }
            v.setOnClickPendingIntent(R.id.b_root, open)
            mgr.updateAppWidget(budgetIds, v)
        }
    }
}