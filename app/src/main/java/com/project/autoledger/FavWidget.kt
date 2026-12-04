package com.project.autoledger

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FavWidget : RefreshWidget()

object FavWidgetUpdater {
    suspend fun update(app: Context, mgr: AppWidgetManager, ids: IntArray, hidden: Boolean) {
        val favs = AppDb.get(app).favDao().list().take(4)
        val v = RemoteViews(app.packageName, R.layout.widget_fav)
        v.setTextViewText(
            R.id.f_title,
            if (favs.isEmpty()) "⭐ 즐겨찾기가 없어요 · 내역 추가에서 저장하세요" else "⭐ 눌러서 바로 기록"
        )
        val btn = intArrayOf(R.id.f_b1, R.id.f_b2, R.id.f_b3, R.id.f_b4)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        for (i in 0..3) {
            val f = favs.getOrNull(i)
            if (f == null) {
                v.setViewVisibility(btn[i], View.INVISIBLE)
                continue
            }
            v.setViewVisibility(btn[i], View.VISIBLE)
            v.setTextViewText(btn[i], if (hidden) f.merchant else "${f.merchant}\n${won(f.amount)}")
            val intent = Intent(app, FavTapReceiver::class.java).putExtra("favId", f.id)
            v.setOnClickPendingIntent(btn[i], PendingIntent.getBroadcast(app, 200 + i, intent, flags))
        }
        mgr.updateAppWidget(ids, v)
    }
}

/** 위젯 버튼을 눌렀을 때 즐겨찾기 내용을 지금 시각의 내역으로 저장 */
class FavTapReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("favId") ?: return
        val app = ctx.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            var msg = "즐겨찾기를 찾지 못했어요"
            try {
                val f = AppDb.get(app).favDao().get(id)
                if (f != null) {
                    TxActions.save(
                        app, null,
                        TxForm(f.type, f.amount, f.merchant, f.categoryId, System.currentTimeMillis(), "")
                    )
                    msg = "${f.merchant} ${won(f.amount)} 기록했어요"
                }
            } catch (e: Exception) {
                msg = "기록하지 못했어요"
            } finally {
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()
                }
                pending.finish()
            }
        }
    }
}