package com.project.autoledger

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.abs
import androidx.compose.foundation.clickable

private class MonthRow(val label: String, val exp: Long, val inc: Long)

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** series마다 같은 순서의 값 목록을 받아 막대를 그림. highlight가 0 이상이면 그 막대만 진하게 */
@Composable
fun BarChart(
    labels: List<String>,
    series: List<List<Long>>,
    colors: List<Color>,
    height: Dp = 150.dp,
    highlight: Int = -1
) {
    val max = (series.maxOfOrNull { it.maxOrNull() ?: 0L } ?: 0L).coerceAtLeast(1L)
    Row(
        Modifier.fillMaxWidth().height(height),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        labels.forEachIndexed { i, label ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    series.forEachIndexed { s, vals ->
                        val v = vals[i]
                        if (v > 0) {
                            val c = if (highlight >= 0 && highlight != i) colors[s].copy(alpha = 0.4f) else colors[s]
                            Box(
                                Modifier.weight(1f).fillMaxHeight((v.toFloat() / max).coerceIn(0.03f, 1f))
                                    .clip(RoundedCornerShape(6.dp)).background(c)
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
fun StatsScreen(
    ym: YM,
    onMonth: (YM) -> Unit,
    txs: List<TxEntity>,
    catMap: Map<String, CatEntity>
) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val stats = remember(txs, catMap) { computeStats(txs, catMap) }
    val primary = MaterialTheme.colorScheme.primary
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    // 최근 6개 기간 (내역이 바뀔 때마다 다시 계산)
    val range by produceState(initialValue = emptyList<TxEntity>(), ym, txs) {
        value = withContext(Dispatchers.IO) { db.txDao().between(ym.shift(-5).start(), ym.end()) }
    }

    val months = remember(range, ym) {
        val periods = (0..5).map { ym.shift(it - 5) }
        val exp = LongArray(6)
        val inc = LongArray(6)
        for (t in range) {
            if (t.type == "transfer") continue
            val i = periods.indexOf(ymOf(t.occurredAt))
            if (i < 0) continue
            if (t.type == "income") inc[i] += t.amount else exp[i] += t.amount
        }
        periods.mapIndexed { i, p -> MonthRow("${p.m + 1}월", exp[i], inc[i]) }
    }

    val cur = months[5].exp
    val prev = months[4].exp
    val diff = cur - prev
    val pct = if (prev > 0) Math.round(abs(diff) * 100.0 / prev) else 0L
    val avg6 = months.sumOf { it.exp } / 6

    val week = remember(txs) {
        val a = LongArray(7)
        for (t in txs) {
            if (t.type != "expense") continue
            val c = Calendar.getInstance().apply { timeInMillis = t.occurredAt }
            a[c.get(Calendar.DAY_OF_WEEK) - 1] += t.amount
        }
        a.toList()
    }
    val weekMax = week.maxOrNull() ?: 0L
    val top5 = remember(txs) { txs.filter { it.type == "expense" }.sortedByDescending { it.amount }.take(5) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { MonthBar(ym, onMonth) }

        item {
            AppCard {
                Text("지난 기간과 비교", style = MaterialTheme.typography.bodySmall, color = sub)
                Spacer(Modifier.height(6.dp))
                if (prev == 0L) {
                    Text("비교할 지난 기간 지출이 없어요", fontWeight = FontWeight.Bold)
                } else {
                    Text(
                        "$pct% ${if (diff > 0) "증가" else "감소"}",
                        fontSize = 24.sp, fontWeight = FontWeight.ExtraBold,
                        color = if (diff > 0) Color(0xFFEF4444) else Color(0xFF16A34A)
                    )
                    Text(
                        "지난 기간보다 ${won(abs(diff))} ${if (diff > 0) "더" else "덜"} 썼어요",
                        style = MaterialTheme.typography.bodySmall, color = sub
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "최근 6개 기간 평균 지출 ${won(avg6)}",
                    style = MaterialTheme.typography.bodySmall, color = sub
                )
            }
        }

        item {
            AppCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("월별 추이", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Legend(primary, "지출")
                        Legend(Color(0xFF38BDF8), "수입")
                    }
                }
                Spacer(Modifier.height(12.dp))
                BarChart(
                    labels = months.map { it.label },
                    series = listOf(months.map { it.exp }, months.map { it.inc }),
                    colors = listOf(primary, Color(0xFF38BDF8))
                )
            }
        }

        item {
            AppCard {
                Text("요일별 지출", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                BarChart(
                    labels = listOf("일", "월", "화", "수", "목", "금", "토"),
                    series = listOf(week),
                    colors = listOf(primary),
                    height = 120.dp,
                    highlight = if (weekMax > 0) week.indexOf(weekMax) else -1
                )
            }
        }

        item {
            AppCard {
                Text("카테고리 순위", fontWeight = FontWeight.Bold)
                if (stats.byCat.isEmpty()) {
                    Text("아직 지출이 없어요", modifier = Modifier.padding(vertical = 20.dp), color = sub)
                } else {
                    val top = stats.byCat.first().sum
                    Spacer(Modifier.height(8.dp))
                    stats.byCat.take(6).forEachIndexed { i, c ->
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = c.id != null) { c.id?.let { Detail.openCategory(it) } }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${i + 1}", Modifier.width(18.dp), color = sub, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            CategoryBadge(emojiOf(c.name), c.color, 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(c.name, fontWeight = FontWeight.Medium)
                                    Text(won(c.sum), fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.height(6.dp))
                                AppProgress(c.sum, top, color = c.color)
                            }
                        }
                    }
                }
            }
        }

        item {
            AppCard {
                Text("가장 큰 지출 TOP 5", fontWeight = FontWeight.Bold)
                if (top5.isEmpty()) {
                    Text("아직 지출이 없어요", modifier = Modifier.padding(vertical = 20.dp), color = sub)
                } else {
                    top5.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            Modifier.fillMaxWidth().clickable { Detail.openMerchant(t.merchant) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryBadge(emojiOf(t.categoryId?.let { catMap[it]?.name }), hexColor(t.categoryId?.let { catMap[it]?.color }), 38.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.merchant, maxLines = 1, fontWeight = FontWeight.Medium)
                                Text(dayLabel(t.occurredAt), style = MaterialTheme.typography.bodySmall, color = sub)
                            }
                            Text(won(t.amount), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}