package com.project.autoledger

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.*
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private const val HOUR = 3_600_000L
private const val DAY = 86_400_000L

object Notify {
    const val CH_ALERT = "alerts"
    const val CH_PAY = "pay"
    const val CH_REPORT = "report"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "예산·이상 지출", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_PAY, "결제 분류", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_REPORT, "주간 리포트", NotificationManager.IMPORTANCE_LOW))
    }

    private fun openApp(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(ctx, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun post(
        ctx: Context, id: Int, channel: String, title: String, text: String,
        actions: List<NotificationCompat.Action> = emptyList()
    ) {
        if (!Health.notifOk(ctx)) return
        ensureChannels(ctx)
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
        actions.forEach { b.addAction(it) }
        try {
            NotificationManagerCompat.from(ctx).notify(id, b.build())
        } catch (e: SecurityException) {
            // 알림 권한이 없으면 건너뜀
        }
    }
}

object Alerts {
    private fun sp(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("chagok_alerts", Context.MODE_PRIVATE)

    fun enabled(ctx: Context, key: String) = sp(ctx).getBoolean("on_$key", true)
    fun setEnabled(ctx: Context, key: String, v: Boolean) = sp(ctx).edit().putBoolean("on_$key", v).apply()

    // 같은 알림을 두 번 보내지 않도록 보낸 기록을 남김
    private fun once(ctx: Context, key: String): Boolean {
        val p = sp(ctx)
        val list = p.getString("done", "")!!.split('\n').filter { it.isNotEmpty() }.toMutableList()
        if (key in list) return false
        list.add(key)
        val keep = if (list.size > 500) list.takeLast(400) else list
        p.edit().putString("done", keep.joinToString("\n")).apply()
        return true
    }

    fun mondayOf(offsetWeeks: Int): Long = Calendar.getInstance().apply {
        firstDayOfWeek = Calendar.MONDAY
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.WEEK_OF_YEAR, offsetWeeks)
    }.timeInMillis

    suspend fun debugReport(ctx: Context): String {
        val sb = StringBuilder("빌드 확인: v2\n")
        Notify.ensureChannels(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        val chOff = nm.getNotificationChannel(Notify.CH_PAY)?.importance == NotificationManager.IMPORTANCE_NONE
        sb.appendLine("알림 권한 ${Health.notifOk(ctx)} · 앱 알림 ${nm.areNotificationsEnabled()} · 결제 분류 채널 꺼짐 $chOff")
        sb.appendLine("결제 분류 스위치 ${enabled(ctx, "catPrompt")}")

        val db = AppDb.get(ctx)
        val cats = db.catDao().list()
        val catMap = cats.associateBy { it.id }
        val now = System.currentTimeMillis()
        val pool = db.txDao().between(now - 60 * DAY, now + 1).filter { it.type == "expense" }
        val targets = pool.filter {
            it.source == "notification" && it.occurredAt >= now - 24 * HOUR &&
                    (it.categoryId == null || !catMap.containsKey(it.categoryId))
        }.sortedByDescending { it.occurredAt }
        sb.appendLine("카테고리 ${cats.size}개 · 최근 지출 ${pool.size}건 · 미분류 대상 ${targets.size}건")
        pool.sortedByDescending { it.occurredAt }.take(4).forEach {
            val cn = it.categoryId?.let { id -> catMap[id]?.name } ?: "없음"
            sb.appendLine("· ${it.merchant} ${it.amount}원 / ${(now - it.occurredAt) / 60000}분 전 / ${it.source} / 카테고리 $cn")
        }

        val used = pool.mapNotNull { it.categoryId }.filter { catMap.containsKey(it) }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
            .take(3).mapNotNull { catMap[it.key] }
        val top = (used + cats.filter { c -> used.none { it.id == c.id } }).take(3)

        val t = targets.firstOrNull()
        if (t == null) {
            sb.append("→ 알림을 보낼 미분류 결제가 없어요")
            return sb.toString()
        }
        if (top.isEmpty()) {
            sb.append("→ 카테고리가 폰에 없어요. 설정에서 '지금 동기화'를 눌러 주세요")
            return sb.toString()
        }
        if (!Health.notifOk(ctx)) {
            sb.append("→ 알림 권한이 꺼져 있어요")
            return sb.toString()
        }

        val nid = t.id.hashCode()
        val actions = top.map { c ->
            val i = Intent(ctx, NotiActionReceiver::class.java)
                .putExtra("txId", t.id).putExtra("catId", c.id).putExtra("nid", nid)
            val pi = PendingIntent.getBroadcast(
                ctx, t.id.hashCode() xor c.id.hashCode(), i,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            NotificationCompat.Action.Builder(0, "${emojiOf(c.name)} ${c.name}", pi).build()
        }
        Notify.post(ctx, nid, Notify.CH_PAY, "💳 새 결제", "${t.merchant} ${won(t.amount)} · 카테고리를 골라 주세요", actions)
        sb.append("→ 알림을 보냈어요 (${t.merchant})")
        return sb.toString()
    }

    /** 동기화가 끝난 뒤 호출됨 */
    suspend fun afterSync(ctx: Context) {
        val p = sp(ctx)
        val now = System.currentTimeMillis()
        val lastScan = p.getLong("lastScan", 0L)
        p.edit().putLong("lastScan", now).apply()
        if (!Health.notifOk(ctx)) return

        val db = AppDb.get(ctx)
        val cats = db.catDao().list().associateBy { it.id }
        if (enabled(ctx, "budget")) budgetAlerts(ctx, db, cats)
        // 처음 실행할 때는 기준 시각만 저장 (과거 내역으로 알림이 쏟아지는 것을 방지)
        if (lastScan != 0L && enabled(ctx, "anomaly")) anomalyAlerts(ctx, db.txDao(), lastScan, now)
        if (enabled(ctx, "catPrompt")) categoryPrompts(ctx, db.txDao(), cats, now)
    }

    private suspend fun budgetAlerts(ctx: Context, db: AppDb, cats: Map<String, CatEntity>) {
        val budgets = db.budgetDao().list().filter { it.amount > 0 }
        if (budgets.isEmpty()) return
        val ym = YM.now()
        val txs = db.txDao().between(ym.start(), ym.end()).filter { it.type == "expense" }
        val total = txs.sumOf { it.amount }
        val byCat = txs.filter { it.categoryId != null }
            .groupBy { it.categoryId!! }.mapValues { e -> e.value.sumOf { it.amount } }

        var sent = 0
        for (b in budgets) {
            if (sent >= 3) break
            val isTotal = b.key == "total"
            val spent = if (isTotal) total else (byCat[b.key] ?: 0L)
            val label = if (isTotal) "이번 달 예산" else (cats[b.key]?.name ?: continue) + " 예산"
            val level = when {
                spent >= b.amount -> 100
                spent * 10 >= b.amount * 8 -> 80
                else -> 0
            }
            if (level == 0) continue
            val tag = "${ym.y}${"%02d".format(ym.m + 1)}-${b.key}"
            if (level == 100) once(ctx, "b-$tag-80")   // 초과를 알렸다면 80%는 건너뜀
            if (!once(ctx, "b-$tag-$level")) continue

            val title = if (level == 100) "🚨 $label 초과" else "⚠️ $label 80% 사용"
            val text = if (level == 100) "${won(spent - b.amount)} 넘게 썼어요 (예산 ${won(b.amount)})"
            else "${won(b.amount - spent)} 남았어요 (예산 ${won(b.amount)})"
            Notify.post(ctx, "bud-$tag-$level".hashCode(), Notify.CH_ALERT, title, text)
            sent++
        }
    }

    private suspend fun anomalyAlerts(ctx: Context, dao: TxDao, lastScan: Long, now: Long) {
        val recent = dao.between(now - 90 * DAY, now + 1).filter { it.type == "expense" }
        val fresh = recent.filter { it.source == "notification" && it.occurredAt > lastScan }
        if (fresh.isEmpty()) return

        val old = recent.filter { it.occurredAt <= lastScan }.map { it.amount }.sorted()
        val bigLimit = if (old.size >= 15) {
            val p95 = old[(old.size * 0.95).toInt().coerceAtMost(old.size - 1)]
            maxOf(50_000L, (p95 * 1.5).toLong())
        } else Long.MAX_VALUE

        var sent = 0
        for (t in fresh) {
            if (sent >= 3) break
            if (t.amount >= bigLimit && once(ctx, "big-${t.id}")) {
                Notify.post(
                    ctx, "big-${t.id}".hashCode(), Notify.CH_ALERT,
                    "💸 평소보다 큰 결제", "${t.merchant} ${won(t.amount)}"
                )
                sent++
                continue
            }
            if (t.merchant == "확인 필요") continue
            val twin = recent.firstOrNull { o ->
                o.id != t.id && o.merchant == t.merchant && o.amount == t.amount &&
                        abs(o.occurredAt - t.occurredAt) <= 10 * 60_000L
            } ?: continue
            val pair = listOf(t.id, twin.id).sorted().joinToString("-")
            if (once(ctx, "dup-$pair")) {
                Notify.post(
                    ctx, "dup-$pair".hashCode(), Notify.CH_ALERT,
                    "👀 같은 결제가 두 번 기록됐을 수 있어요",
                    "${t.merchant} ${won(t.amount)} · 중복이면 내역에서 삭제해 주세요"
                )
                sent++
            }
        }
    }

    private suspend fun categoryPrompts(ctx: Context, dao: TxDao, cats: Map<String, CatEntity>, now: Long) {
        val pool = dao.between(now - 60 * DAY, now + 1).filter { it.type == "expense" }
        val used = pool.mapNotNull { it.categoryId }.filter { cats.containsKey(it) }
            .groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }.take(3).mapNotNull { cats[it.key] }
        // 사용 기록이 부족하면 나머지는 전체 카테고리에서 채움
        val top = (used + cats.values.filter { c -> used.none { it.id == c.id } }).take(3)
        if (top.isEmpty()) return

        val targets = pool.filter {
            it.source == "notification" && it.occurredAt >= now - 24 * HOUR &&
                    (it.categoryId == null || !cats.containsKey(it.categoryId))
        }.sortedByDescending { it.occurredAt }.take(3)

        for (t in targets) {
            if (!once(ctx, "ask-${t.id}")) continue
            val nid = t.id.hashCode()
            val actions = top.map { c ->
                val i = Intent(ctx, NotiActionReceiver::class.java)
                    .putExtra("txId", t.id).putExtra("catId", c.id).putExtra("nid", nid)
                val pi = PendingIntent.getBroadcast(
                    ctx, t.id.hashCode() xor c.id.hashCode(), i,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                NotificationCompat.Action.Builder(0, "${emojiOf(c.name)} ${c.name}", pi).build()
            }
            Notify.post(
                ctx, nid, Notify.CH_PAY, "💳 새 결제",
                "${t.merchant} ${won(t.amount)} · 카테고리를 골라 주세요", actions
            )
        }
    }
}

/** 알림의 카테고리 버튼을 눌렀을 때 실행됨 */
class NotiActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val txId = intent.getStringExtra("txId") ?: return
        val catId = intent.getStringExtra("catId") ?: return
        val nid = intent.getIntExtra("nid", 0)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AppDb.get(ctx).txDao()
                val t = dao.get(txId)
                if (t != null && !t.deleted) {
                    dao.upsert(t.copy(categoryId = catId, synced = false, editedAt = System.currentTimeMillis()))
                    SyncWorker.enqueue(ctx)
                    if (t.merchant != "확인 필요") {
                        runCatching {
                            Supa.client.auth.awaitInitialization()
                            Supa.client.from("category_rules").upsert(RuleUp(t.merchant, catId)) {
                                onConflict = "user_id,keyword"
                            }
                        }
                    }
                }
                NotificationManagerCompat.from(ctx).cancel(nid)
            } finally {
                pending.finish()
            }
        }
    }
}

class WeeklyReportWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!Alerts.enabled(ctx, "weekly") || !Health.notifOk(ctx)) return Result.success()

        try {
            SyncEngine.run(ctx)   // 최신 내역을 먼저 받아 봄
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 인터넷이 없으면 폰에 있는 내역으로 계산
        }

        val db = AppDb.get(ctx)
        val cats = db.catDao().list().associateBy { it.id }
        val last = db.txDao().between(Alerts.mondayOf(-1), Alerts.mondayOf(0)).filter { it.type == "expense" }
        val prev = db.txDao().between(Alerts.mondayOf(-2), Alerts.mondayOf(-1)).filter { it.type == "expense" }
        val total = last.sumOf { it.amount }
        if (total == 0L) return Result.success()

        val before = prev.sumOf { it.amount }
        val parts = mutableListOf<String>()
        if (before > 0) {
            val pct = Math.round(abs(total - before) * 100.0 / before)
            parts += if (total >= before) "그 전주보다 $pct% 늘었어요" else "그 전주보다 $pct% 줄었어요"
        }
        val top = last.groupBy { it.categoryId }.mapValues { e -> e.value.sumOf { it.amount } }
            .entries.maxByOrNull { it.value }
        if (top != null) {
            val name = top.key?.let { cats[it]?.name } ?: "미분류"
            parts += "가장 많이 쓴 곳은 ${emojiOf(name)} $name ${won(top.value)}"
        }
        Notify.post(ctx, 2001, Notify.CH_REPORT, "📊 지난주 지출 ${won(total)}", parts.joinToString(" · "))
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            val c = Calendar.getInstance().apply {
                firstDayOfWeek = Calendar.MONDAY
                set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 7)
            val delay = c.timeInMillis - System.currentTimeMillis()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "weekly",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WeeklyReportWorker>(7, TimeUnit.DAYS)
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
            )
        }
    }
}

@Composable
private fun AlertRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun AlertSettingsCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var budget by remember { mutableStateOf(Alerts.enabled(ctx, "budget")) }
    var anomaly by remember { mutableStateOf(Alerts.enabled(ctx, "anomaly")) }
    var weekly by remember { mutableStateOf(Alerts.enabled(ctx, "weekly")) }
    var prompt by remember { mutableStateOf(Alerts.enabled(ctx, "catPrompt")) }
    var report by remember { mutableStateOf<String?>(null) }

    AppCard {
        Text("알림", fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        AlertRow("예산 알림", "예산의 80%, 100%에 도달하면 알려줘요", budget) {
            budget = it; Alerts.setEnabled(ctx, "budget", it)
        }
        AlertRow("이상 지출 알림", "평소보다 큰 결제나 중복으로 보이는 결제", anomaly) {
            anomaly = it; Alerts.setEnabled(ctx, "anomaly", it)
        }
        AlertRow("결제 분류 알림", "분류되지 않은 새 결제를 알림에서 바로 분류", prompt) {
            prompt = it; Alerts.setEnabled(ctx, "catPrompt", it)
        }
        AlertRow("주간 리포트", "매주 월요일 오전 9시에 지난주 요약", weekly) {
            weekly = it; Alerts.setEnabled(ctx, "weekly", it)
        }
        if (!Health.notifOk(ctx)) {
            Text(
                "아래 '경고 알림 권한'을 허용해야 알림을 받을 수 있어요",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            shape = RoundedCornerShape(14.dp),
            onClick = {
                scope.launch(Dispatchers.IO) {
                    val amt = (10..90).random() * 100
                    Ingest.process(ctx, "test", "KB Pay", "승인\n테스트가게 ${"%,d".format(amt)}원\n일시불")
                }
            }
        ) { Text("분류 알림 테스트") }
    }
}