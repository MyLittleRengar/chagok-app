package com.project.autoledger

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import androidx.compose.ui.platform.LocalContext

@Serializable
data class SchedRec(
    val id: String,
    val name: String,
    val amount: Long,
    val type: String,
    @SerialName("day_of_month") val dayOfMonth: Int,
    val active: Boolean,
    @SerialName("start_month") val startMonth: String
)

@Serializable
data class SchedInst(
    val id: String,
    val name: String,
    val kind: String,
    @SerialName("monthly_amount") val monthlyAmount: Long,
    @SerialName("total_months") val totalMonths: Int,
    @SerialName("paid_count") val paidCount: Int,
    @SerialName("day_of_month") val dayOfMonth: Int,
    @SerialName("start_month") val startMonth: String
)

private class SItem(
    val key: String, val date: LocalDate, val name: String, val amount: Long,
    val income: Boolean, val tag: String, val status: Int,   // 0 완료, 1 예정, 2 확인 필요
    val rrule: String? = null
)

private fun clamped(y: Int, m0: Int, d: Int): LocalDate {
    val base = LocalDate.of(y, 1, 1).plusMonths(m0.toLong())
    return base.withDayOfMonth(minOf(d, base.lengthOfMonth()))
}

private fun buildItems(
    recs: List<SchedRec>, insts: List<SchedInst>, txs: List<TxEntity>,
    a: LocalDate, b: LocalDate, isCurrent: Boolean, today: LocalDate
): List<SItem> {
    val out = mutableListOf<SItem>()
    fun st(d: LocalDate) = if (ChronoUnit.DAYS.between(today, d) >= 0) 1 else 2
    fun paid(name: String, type: String) =
        txs.any { it.type == type && it.merchant.trim().equals(name.trim(), ignoreCase = true) }

    for (r in recs) {
        if (!r.active) continue
        var found: LocalDate? = null
        for (k in 0..1) {
            val c = clamped(a.year, a.monthValue - 1 + k, r.dayOfMonth)
            if (!c.isBefore(a) && c.isBefore(b)) {
                found = c; break
            }
        }
        val due = found ?: continue
        val start = runCatching { LocalDate.parse(r.startMonth) }.getOrNull()
        if (start != null && start.isAfter(due)) continue
        out += SItem(
            "r-${r.id}",
            due,
            r.name,
            r.amount,
            r.type == "income",
            "반복",
            if (paid(r.name, r.type)) 0 else st(due),
            CalAdd.rule(r.dayOfMonth)
        )
    }
    for (i in insts) {
        val s0 = runCatching { LocalDate.parse(i.startMonth) }.getOrNull() ?: continue
        val tag = if (i.kind == "loan") "대출" else "할부"
        fun due(n: Int) = clamped(s0.year, s0.monthValue - 1 + n, i.dayOfMonth)
        if (i.paidCount > 0) {
            val last = due(i.paidCount - 1)
            if (!last.isBefore(a) && last.isBefore(b)) out += SItem(
                "i-${i.id}-p",
                last,
                i.name,
                i.monthlyAmount,
                false,
                tag,
                0
            )
        }
        if (i.paidCount < i.totalMonths) {
            val nx = due(i.paidCount)
            if (nx.isBefore(b) && (!nx.isBefore(a) || isCurrent)) {
                out += SItem(
                    "i-${i.id}-n",
                    nx,
                    i.name,
                    i.monthlyAmount,
                    false,
                    tag,
                    st(nx),
                    CalAdd.rule(i.dayOfMonth, i.totalMonths - i.paidCount)
                )
            }
        }
    }
    return out.sortedBy { it.date }
}

@Composable
fun SchedulePane(ym: YM, onMonth: (YM) -> Unit, txs: List<TxEntity>, budgets: List<BudgetEntity>) {
    val sub = MaterialTheme.colorScheme.onSurfaceVariant
    val ctx = LocalContext.current
    var data by remember { mutableStateOf<Triple<List<SchedRec>, List<SchedInst>, Boolean>?>(null) }

    LaunchedEffect(txs) {
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val recs = Supa.client.from("recurring")
                    .select(
                        Columns.list(
                            "id",
                            "name",
                            "amount",
                            "type",
                            "day_of_month",
                            "active",
                            "start_month"
                        )
                    )
                    .decodeList<SchedRec>()
                val insts = Supa.client.from("installments")
                    .select(
                        Columns.list(
                            "id",
                            "name",
                            "kind",
                            "monthly_amount",
                            "total_months",
                            "paid_count",
                            "day_of_month",
                            "start_month"
                        )
                    )
                    .decodeList<SchedInst>()
                recs to insts
            }
        }
        val prev = data
        data = r.fold(
            { Triple(it.first, it.second, false) },
            { Triple(prev?.first ?: emptyList(), prev?.second ?: emptyList(), true) }
        )
    }

    val zone = remember { ZoneId.systemDefault() }
    val isCurrent = ym == YM.now()
    val today = LocalDate.now()
    val a = Instant.ofEpochMilli(ym.start()).atZone(zone).toLocalDate()
    val b = Instant.ofEpochMilli(ym.end()).atZone(zone).toLocalDate()

    val items = remember(data, ym, txs) {
        data?.let { buildItems(it.first, it.second, txs, a, b, isCurrent, today) } ?: emptyList()
    }
    val pendingOut = items.filter { !it.income && it.status != 0 }.sumOf { it.amount }
    val pendingIn = items.filter { it.income && it.status != 0 }.sumOf { it.amount }
    val expense = txs.filter { it.type == "expense" }.sumOf { it.amount }
    val total = budgets.firstOrNull { it.key == "total" }?.amount ?: 0L
    val free = if (total > 0 && isCurrent) total - expense - pendingOut else null

    LazyColumn(
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { MonthBar(ym, onMonth) }

        if (data?.third == true) {
            item {
                Text(
                    "불러오지 못했어요. 인터넷 연결을 확인해 주세요",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppCard(Modifier.weight(1f)) {
                    Text("남은 예정 지출", style = MaterialTheme.typography.labelSmall, color = sub)
                    Text(won(pendingOut), fontWeight = FontWeight.ExtraBold, maxLines = 1)
                }
                AppCard(Modifier.weight(1f)) {
                    Text("남은 예정 수입", style = MaterialTheme.typography.labelSmall, color = sub)
                    Text(
                        won(pendingIn),
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF3B82F6),
                        maxLines = 1
                    )
                }
            }
        }

        free?.let { f ->
            item {
                AppCard {
                    Text(
                        "예산에서 예정 지출을 뺀 금액",
                        style = MaterialTheme.typography.bodySmall,
                        color = sub
                    )
                    Text(
                        if (f >= 0) won(f) else "${won(-f)} 부족",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (f < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "월 예산 ${won(total)} − 지출 ${won(expense)} − 예정 ${won(pendingOut)}",
                        style = MaterialTheme.typography.bodySmall, color = sub
                    )
                }
            }
        }

        item {
            AppCard {
                Text("이번 기간 예정표", fontWeight = FontWeight.Bold)
                if (data == null) {
                    Text("불러오는 중...", color = sub, modifier = Modifier.padding(vertical = 20.dp))
                } else if (items.isEmpty()) {
                    Text(
                        "이 기간에 예정된 반복 지출·할부·대출이 없어요",
                        color = sub, modifier = Modifier.padding(vertical = 20.dp)
                    )
                } else {
                    items.forEachIndexed { i, it ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        val d = ChronoUnit.DAYS.between(today, it.date)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.width(56.dp)) {
                                Text(
                                    "${it.date.monthValue}/${it.date.dayOfMonth}",
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    it.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREA),
                                    style = MaterialTheme.typography.bodySmall, color = sub
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(it.name, maxLines = 1, fontWeight = FontWeight.Medium)
                                Text(
                                    it.tag,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sub
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    (if (it.income) "+" else "-") + won(it.amount),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (it.income) Color(0xFF3B82F6) else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    when (it.status) {
                                        0 -> "완료"
                                        2 -> "확인 필요"
                                        else -> if (d == 0L) "오늘" else "D-$d"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = when (it.status) {
                                        0 -> Color(0xFF16A34A)
                                        2 -> Color(0xFFD97706)
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                )
                            }
                            it.rrule?.let { rule ->
                                TextButton(onClick = {
                                    CalAdd.addPayment(
                                        ctx,
                                        it.name,
                                        it.amount,
                                        it.income,
                                        it.tag,
                                        it.date,
                                        rule
                                    )
                                }) { Text("📅") }
                            }
                        }
                    }
                }
            }
        }
    }
}