package com.project.autoledger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class CatSum(val name: String, val color: Color, val sum: Long)
data class MonthStats(val expense: Long, val income: Long, val byCat: List<CatSum>, val uncat: Int)

fun computeStats(txs: List<TxEntity>, catMap: Map<String, CatEntity>): MonthStats {
    var expense = 0L
    var income = 0L
    var uncat = 0
    val sums = LinkedHashMap<String?, Long>()
    for (t in txs) {
        if (t.type == "transfer") continue
        if (t.type == "income") {
            income += t.amount
            continue
        }
        expense += t.amount
        val known = t.categoryId?.let { catMap[it] }
        if (known == null) uncat++
        val key = if (known == null) null else t.categoryId
        sums[key] = (sums[key] ?: 0L) + t.amount
    }
    val byCat = sums.entries.map { (id, sum) ->
        val c = id?.let { catMap[it] }
        CatSum(c?.name ?: "미분류", hexColor(c?.color ?: "#9ca3af"), sum)
    }.sortedByDescending { it.sum }
    return MonthStats(expense, income, byCat, uncat)
}

@Composable
fun MonthBar(ym: YM, onChange: (YM) -> Unit) {
    val canNext = ym.start() < YM.now().start()
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = { onChange(ym.prev()) }) { Text("‹", fontSize = 26.sp) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(ym.label(), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            ym.rangeLabel()?.let {
                Text(
                    it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        TextButton(onClick = { onChange(ym.next()) }, enabled = canNext) { Text("›", fontSize = 26.sp) }
    }
}

@Composable
fun HomeScreen(
    ym: YM,
    onMonth: (YM) -> Unit,
    txs: List<TxEntity>,
    catMap: Map<String, CatEntity>,
    budgetTotal: Long,
    onOpen: (TxEntity) -> Unit,
    onSeeAll: () -> Unit,
    onUncat: () -> Unit
) {
    val stats = remember(txs, catMap) { computeStats(txs, catMap) }
    val dark = isSystemInDarkTheme()

    LazyColumn(
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { MonthBar(ym, onMonth) }

        // 요약 카드
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(BrandGradient).padding(22.dp)
            ) {
                Text("${ym.m + 1}월 총 지출", color = Color.White.copy(alpha = 0.8f))
                Text(
                    won(stats.expense), color = Color.White,
                    fontSize = 34.sp, fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("수입 +${won(stats.income)}", "${txs.size}건").forEach {
                        Text(
                            it, color = Color.White, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.2f))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
                if (budgetTotal > 0) {
                    Spacer(Modifier.height(16.dp))
                    val pct = (stats.expense * 100 / budgetTotal).toInt()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("월 예산 ${won(budgetTotal)}", color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodySmall)
                        Text("$pct%", color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(
                            Modifier.fillMaxHeight()
                                .fillMaxWidth((stats.expense.toFloat() / budgetTotal).coerceIn(0f, 1f))
                                .clip(RoundedCornerShape(50)).background(Color.White)
                        )
                    }
                }
            }
        }

        // 미분류 알림
        if (stats.uncat > 0) {
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(if (dark) Color(0x33F59E0B) else Color(0xFFFEF3C7))
                        .clickable(onClick = onUncat).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("⚠️")
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "분류하지 않은 지출이 ${stats.uncat}건 있어요",
                        modifier = Modifier.weight(1f),
                        color = if (dark) Color(0xFFFCD34D) else Color(0xFF92400E),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text("›", color = if (dark) Color(0xFFFCD34D) else Color(0xFF92400E))
                }
            }
        }

        // 카테고리별 지출
        item {
            AppCard {
                Text("카테고리", fontWeight = FontWeight.Bold)
                if (stats.byCat.isEmpty()) {
                    Text(
                        "아직 지출이 없어요",
                        modifier = Modifier.padding(vertical = 20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val top = stats.byCat.first().sum
                    Spacer(Modifier.height(8.dp))
                    stats.byCat.take(6).forEach { c ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryBadge(emojiOf(c.name), c.color, 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(c.name, fontWeight = FontWeight.Medium)
                                    Text(
                                        won(c.sum),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                AppProgress(c.sum, top, color = c.color)
                            }
                        }
                    }
                }
            }
        }

        // 최근 내역
        item {
            AppCard {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("최근 내역", fontWeight = FontWeight.Bold)
                    Text(
                        "전체 보기 ›", color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clickable(onClick = onSeeAll).padding(4.dp)
                    )
                }
                if (txs.isEmpty()) {
                    Text(
                        "이 달의 내역이 없어요",
                        modifier = Modifier.padding(vertical = 20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                } else {
                    txs.take(5).forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        TxRow(t, t.categoryId?.let { catMap[it] }) { onOpen(t) }
                    }
                }
            }
        }
    }
}