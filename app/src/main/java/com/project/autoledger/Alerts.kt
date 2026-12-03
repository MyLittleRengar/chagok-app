package com.project.autoledger

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
    const val CH_DAILY = "daily"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "예산·이상 지출", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_PAY, "결제 분류", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_REPORT, "주간 리포트", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DAILY, "오늘의 한도", NotificationManager.IMPORTANCE_DEFAULT))
    }

    // tab이 있으면 알림을 눌렀을 때 해당 탭으로 이동 (tx, stats, plan)
    private fun openApp(ctx: Context, tab: String?): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (tab != null) i.putExtra("tab", tab)
        return PendingIntent.getActivity(
            ctx, tab?.hashCode() ?: 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    fun post(
        ctx: Context, id: Int, channel: String, title: String, text: String,
        actions: List<NotificationCompat.Action> = emptyList(),
        tab: String? = null
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                AppDb.get(ctx).inboxDao()
                    .insert(InboxEntity(title = title, text = text, tab = tab, at = System.currentTimeMillis()))
            }
        }
        if (!Health.notifOk(ctx)) return
        ensureChannels(ctx)
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx, tab))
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
    private val DEFAULT_OFF = setOf("daily")

    private fun sp(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("chagok_alerts", Context.MODE_PRIVATE)

    fun enabled(ctx: Context, key: String) = sp(ctx).getBoolean("on_$key", key !in DEFAULT_OFF)
    fun setEnabled(ctx: Context, key: String, v: Boolean) = sp(ctx).edit().putBoolean("on_$key", v).apply()

    fun dailyHm(ctx: Context) = sp(ctx).getInt("dailyH", 8) to sp(ctx).getInt("dailyM", 0)
    fun setDailyHm(ctx: Context, h: Int, m: Int) =
        sp(ctx).edit().putInt("dailyH", h).putInt("dailyM", m).apply()

    fun weeklyDow(ctx: Context) = sp(ctx).getInt("weeklyDow", Calendar.MONDAY)
    fun weeklyHm(ctx: Context) = sp(ctx).getInt("weeklyH", 9) to sp(ctx).getInt("weeklyM", 0)
    fun setWeekly(ctx: Context, dow: Int, h: Int, m: Int) =
        sp(ctx).edit().putInt("weeklyDow", dow).putInt("weeklyH", h).putInt("weeklyM", m).apply()

    fun salaryMin(ctx: Context) = sp(ctx).getLong("salaryMin", 1_000_000L)
    fun setSalaryMin(ctx: Context, v: Long) = sp(ctx).edit().putLong("salaryMin", v).apply()

    /** 지금부터 다음 hour:min(요일 지정 시 그 요일)까지의 시간 */
    fun delayUntil(hour: Int, min: Int, dow: Int?): Long {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, min)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (dow != null) set(Calendar.DAY_OF_WEEK, dow)
        }
        val now = System.currentTimeMillis()
        if (c.timeInMillis <= now) c.add(if (dow != null) Calendar.WEEK_OF_YEAR else Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis - now
    }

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
        if (enabled(ctx, "dailyOver")) dailyOver(ctx)
        // 처음 실행할 때는 기준 시각만 저장 (과거 내역으로 알림이 쏟아지는 것을 방지)
        if (lastScan != 0L) {
            if (enabled(ctx, "anomaly")) anomalyAlerts(ctx, db.txDao(), lastScan, now)
            if (enabled(ctx, "salary")) salaryAlerts(ctx, db.txDao(), lastScan, now)
        }
        if (enabled(ctx, "catPrompt")) categoryPrompts(ctx, db.txDao(), cats, now)
    }

    // ───── 오늘의 한도 ─────
    private class DayBudget(val total: Long, val expense: Long, val todaySpent: Long, val perDay: Long)

    private suspend fun dayBudget(ctx: Context): DayBudget? {
        val db = AppDb.get(ctx)
        val total = db.budgetDao().list().firstOrNull { it.key == "total" }?.amount ?: 0L
        if (total <= 0L) return null
        val ym = YM.now()
        val now = System.currentTimeMillis()
        val txs = db.txDao().between(ym.start(), ym.end()).filter { it.type == "expense" }
        val expense = txs.sumOf { it.amount }
        val today = startOfDay(now)
        val todaySpent = txs.filter { it.occurredAt >= today }.sumOf { it.amount }
        val leftDays = (ym.daysIn() - dayIdx(now, ym.start())).coerceAtLeast(1)
        val perDay = (total - (expense - todaySpent)) / leftDays
        return DayBudget(total, expense, todaySpent, perDay)
    }

    /** 오늘 쓸 수 있는 금액 알림. 월 전체 예산이 없으면 false */
    suspend fun postDaily(ctx: Context): Boolean {
        val d = dayBudget(ctx) ?: return false
        val usedPct = d.expense * 100 / d.total
        if (d.perDay <= 0L) {
            Notify.post(
                ctx, 3001, Notify.CH_DAILY, "☀️ 이번 달 예산을 모두 사용했어요",
                "예산 ${won(d.total)} 중 ${usedPct}% 사용"
            )
        } else {
            val left = (d.perDay - d.todaySpent).coerceAtLeast(0L)
            Notify.post(
                ctx, 3001, Notify.CH_DAILY, "☀️ 오늘 쓸 수 있는 금액 ${won(left)}",
                "하루 권장 ${won(d.perDay)} · 이번 달 예산의 ${usedPct}% 사용"
            )
        }
        return true
    }

    private suspend fun dailyOver(ctx: Context) {
        val d = dayBudget(ctx) ?: return
        if (d.perDay <= 0L || d.todaySpent <= d.perDay) return
        val c = Calendar.getInstance()
        val key = "over-%04d%02d%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        if (!once(ctx, key)) return
        Notify.post(
            ctx, key.hashCode(), Notify.CH_ALERT, "🚨 오늘 한도를 넘었어요",
            "오늘 ${won(d.todaySpent)} 사용 · 하루 권장 ${won(d.perDay)}", tab = "plan"
        )
    }

    // ───── 큰 입금 ─────
    suspend fun postSalary(ctx: Context, id: String, amount: Long) {
        val total = AppDb.get(ctx).budgetDao().list().firstOrNull { it.key == "total" }?.amount ?: 0L
        val text = if (total <= 0L) "이번 달 예산을 정해 볼까요? 눌러서 계획 탭을 열어요"
        else "예산 ${won(total)}을 점검하고 저축 목표에 얼마를 보낼지 정해 보세요"
        Notify.post(
            ctx, "pay-$id".hashCode(), Notify.CH_ALERT,
            "💰 큰 입금이 들어왔어요 +${won(amount)}", text, tab = "plan"
        )
    }

    private suspend fun salaryAlerts(ctx: Context, dao: TxDao, lastScan: Long, now: Long) {
        val min = salaryMin(ctx)
        val list = dao.between(now - 7 * DAY, now + 1).filter {
            it.type == "income" && it.source == "notification" && it.occurredAt > lastScan && it.amount >= min
        }.sortedByDescending { it.amount }
        var sent = 0
        for (t in list) {
            if (sent >= 2) break
            if (once(ctx, "pay-${t.id}")) {
                postSalary(ctx, t.id, t.amount)
                sent++
            }
        }
    }

    // ───── 주간 리포트 (선택한 시점 기준 최근 7일) ─────
    suspend fun postWeekly(ctx: Context): Boolean {
        val db = AppDb.get(ctx)
        val cats = db.catDao().list().associateBy { it.id }
        val now = System.currentTimeMillis()
        val last = db.txDao().between(now - 7 * DAY, now + 1).filter { it.type == "expense" }
        val prev = db.txDao().between(now - 14 * DAY, now - 7 * DAY).filter { it.type == "expense" }
        val total = last.sumOf { it.amount }
        if (total == 0L) return false

        val before = prev.sumOf { it.amount }
        val parts = mutableListOf<String>()
        if (before > 0) {
            val pct = Math.round(abs(total - before) * 100.0 / before)
            parts += if (total >= before) "그 전 7일보다 $pct% 늘었어요" else "그 전 7일보다 $pct% 줄었어요"
        }
        val top = last.groupBy { it.categoryId }.mapValues { e -> e.value.sumOf { it.amount } }
            .entries.maxByOrNull { it.value }
        if (top != null) {
            val name = top.key?.let { cats[it]?.name } ?: "미분류"
            parts += "가장 많이 쓴 곳은 ${emojiOf(name)} $name ${won(top.value)}"
        }
        Notify.post(
            ctx, 2001, Notify.CH_REPORT, "📊 최근 7일 지출 ${won(total)}",
            parts.joinToString(" · "), tab = "stats"
        )
        return true
    }

    // ───── 기존 알림 ─────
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
            Notify.post(ctx, "bud-$tag-$level".hashCode(), Notify.CH_ALERT, title, text, tab = "plan")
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
                    "💸 평소보다 큰 결제", "${t.merchant} ${won(t.amount)}", tab = "tx"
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
                    "${t.merchant} ${won(t.amount)} · 중복이면 내역에서 삭제해 주세요", tab = "tx"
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
        Alerts.postWeekly(ctx)
        return Result.success()
    }

    companion object {
        /** replace가 true면 설정 변경을 바로 반영, false면 이미 예약돼 있으면 그대로 둠 */
        fun schedule(ctx: Context, replace: Boolean = false) {
            val wm = WorkManager.getInstance(ctx)
            if (!Alerts.enabled(ctx, "weekly")) {
                wm.cancelUniqueWork("weekly")
                return
            }
            val (h, m) = Alerts.weeklyHm(ctx)
            val delay = Alerts.delayUntil(h, m, Alerts.weeklyDow(ctx))
            wm.enqueueUniquePeriodicWork(
                "weekly",
                if (replace) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WeeklyReportWorker>(7, TimeUnit.DAYS)
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
            )
        }
    }
}

class DailyLimitWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!Alerts.enabled(ctx, "daily") || !Health.notifOk(ctx)) return Result.success()
        try {
            SyncEngine.run(ctx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 인터넷이 없으면 폰에 있는 내역으로 계산
        }
        Alerts.postDaily(ctx)
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context, replace: Boolean = false) {
            val wm = WorkManager.getInstance(ctx)
            if (!Alerts.enabled(ctx, "daily")) {
                wm.cancelUniqueWork("daily")
                return
            }
            val (h, m) = Alerts.dailyHm(ctx)
            val delay = Alerts.delayUntil(h, m, null)
            wm.enqueueUniquePeriodicWork(
                "daily",
                if (replace) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DailyLimitWorker>(1, TimeUnit.DAYS)
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
            )
        }
    }
}

private fun fmtHm(h: Int, m: Int): String =
    (if (h < 12) "오전" else "오후") + " ${if (h % 12 == 0) 12 else h % 12}:${"%02d".format(m)}"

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
private fun TimeButton(label: String, hour: Int, min: Int, onPick: (Int, Int) -> Unit) {
    val ctx = LocalContext.current
    OutlinedButton(
        shape = RoundedCornerShape(14.dp),
        onClick = { TimePickerDialog(ctx, { _, h, m -> onPick(h, m) }, hour, min, false).show() }
    ) { Text("$label ${fmtHm(hour, min)}") }
}

@Composable
fun AlertSettingsCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var budget by remember { mutableStateOf(Alerts.enabled(ctx, "budget")) }
    var anomaly by remember { mutableStateOf(Alerts.enabled(ctx, "anomaly")) }
    var prompt by remember { mutableStateOf(Alerts.enabled(ctx, "catPrompt")) }
    var over by remember { mutableStateOf(Alerts.enabled(ctx, "dailyOver")) }
    var daily by remember { mutableStateOf(Alerts.enabled(ctx, "daily")) }
    var salary by remember { mutableStateOf(Alerts.enabled(ctx, "salary")) }
    var weekly by remember { mutableStateOf(Alerts.enabled(ctx, "weekly")) }
    var dHm by remember { mutableStateOf(Alerts.dailyHm(ctx)) }
    var wDow by remember { mutableIntStateOf(Alerts.weeklyDow(ctx)) }
    var wHm by remember { mutableStateOf(Alerts.weeklyHm(ctx)) }
    var sMin by remember { mutableLongStateOf(Alerts.salaryMin(ctx)) }
    var note by remember { mutableStateOf<String?>(null) }
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    fun preview(block: suspend () -> String) {
        note = "확인 중..."
        scope.launch(Dispatchers.IO) {
            val r = block()
            withContext(Dispatchers.Main) { note = r }
        }
    }

    AppCard {
        Text("알림", fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        AlertRow("예산 알림", "예산의 80%, 100%에 도달하면 알려줘요", budget) {
            budget = it; Alerts.setEnabled(ctx, "budget", it)
        }
        AlertRow("한도 초과 알림", "오늘 지출이 하루 권장 금액을 넘으면 알려줘요", over) {
            over = it; Alerts.setEnabled(ctx, "dailyOver", it)
        }
        AlertRow("이상 지출 알림", "평소보다 큰 결제나 중복으로 보이는 결제", anomaly) {
            anomaly = it; Alerts.setEnabled(ctx, "anomaly", it)
        }
        AlertRow("결제 분류 알림", "분류되지 않은 새 결제를 알림에서 바로 분류", prompt) {
            prompt = it; Alerts.setEnabled(ctx, "catPrompt", it)
        }

        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)

        AlertRow("오늘의 한도 알림", "매일 정한 시각에 오늘 쓸 수 있는 금액을 알려줘요", daily) {
            daily = it; Alerts.setEnabled(ctx, "daily", it); DailyLimitWorker.schedule(ctx, true)
        }
        if (daily) {
            TimeButton("알림 시각", dHm.first, dHm.second) { h, m ->
                dHm = h to m
                Alerts.setDailyHm(ctx, h, m)
                DailyLimitWorker.schedule(ctx, true)
            }
            Text(
                "월 전체 예산을 정해 두어야 알림이 와요. 몇 분 정도 늦을 수 있어요.",
                style = MaterialTheme.typography.bodySmall, color = sub,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)

        AlertRow("큰 입금 알림", "월급처럼 큰 입금이 기록되면 예산을 정하도록 알려줘요", salary) {
            salary = it; Alerts.setEnabled(ctx, "salary", it)
        }
        if (salary) {
            Text("이 금액 이상일 때", style = MaterialTheme.typography.labelLarge, color = sub)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(500_000L to "50만원", 1_000_000L to "100만원", 2_000_000L to "200만원", 3_000_000L to "300만원")
                    .forEach { (v, label) ->
                        FilterChip(
                            selected = sMin == v,
                            onClick = { sMin = v; Alerts.setSalaryMin(ctx, v) },
                            label = { Text(label) }
                        )
                    }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)

        AlertRow("주간 리포트", "선택한 요일·시각에 최근 7일 지출을 요약해요", weekly) {
            weekly = it; Alerts.setEnabled(ctx, "weekly", it); WeeklyReportWorker.schedule(ctx, true)
        }
        if (weekly) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Calendar.MONDAY to "월", Calendar.TUESDAY to "화", Calendar.WEDNESDAY to "수",
                    Calendar.THURSDAY to "목", Calendar.FRIDAY to "금", Calendar.SATURDAY to "토",
                    Calendar.SUNDAY to "일"
                ).forEach { (dow, label) ->
                    FilterChip(
                        selected = wDow == dow,
                        onClick = {
                            wDow = dow
                            Alerts.setWeekly(ctx, dow, wHm.first, wHm.second)
                            WeeklyReportWorker.schedule(ctx, true)
                        },
                        label = { Text(label) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            TimeButton("알림 시각", wHm.first, wHm.second) { h, m ->
                wHm = h to m
                Alerts.setWeekly(ctx, wDow, h, m)
                WeeklyReportWorker.schedule(ctx, true)
            }
        }

        if (!Health.notifOk(ctx)) {
            Text(
                "아래 '경고 알림 권한'을 허용해야 알림을 받을 수 있어요",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        Spacer(Modifier.height(10.dp))
        Text("미리보기", style = MaterialTheme.typography.labelLarge, color = sub)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                shape = RoundedCornerShape(14.dp),
                onClick = {
                    preview {
                        if (Alerts.postDaily(ctx)) "한도 알림을 보냈어요" else "월 전체 예산이 없어서 보낼 내용이 없어요"
                    }
                }
            ) { Text("한도 알림") }
            OutlinedButton(
                shape = RoundedCornerShape(14.dp),
                onClick = {
                    preview {
                        if (Alerts.postWeekly(ctx)) "주간 리포트를 보냈어요" else "최근 7일 지출이 없어요"
                    }
                }
            ) { Text("주간 리포트") }
            OutlinedButton(
                shape = RoundedCornerShape(14.dp),
                onClick = {
                    preview {
                        Alerts.postSalary(ctx, "test", Alerts.salaryMin(ctx))
                        "큰 입금 알림을 보냈어요"
                    }
                }
            ) { Text("큰 입금") }
            OutlinedButton(
                shape = RoundedCornerShape(14.dp),
                onClick = {
                    scope.launch(Dispatchers.IO) {
                        val amt = (10..90).random() * 100
                        Ingest.process(ctx, "test", "KB Pay", "승인\n테스트가게 ${"%,d".format(amt)}원\n일시불")
                    }
                }
            ) { Text("분류 알림") }
        }
        note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = sub, modifier = Modifier.padding(top = 8.dp))
        }
    }
}