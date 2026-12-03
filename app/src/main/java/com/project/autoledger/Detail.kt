package com.project.autoledger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class DetailTarget {
    data class Merchant(val name: String) : DetailTarget()
    data class Category(val id: String) : DetailTarget()
}

/** 어느 화면에서든 Detail.openXxx()로 상세 시트를 열 수 있음 */
object Detail {
    var target by mutableStateOf<DetailTarget?>(null)
    fun openMerchant(name: String) { target = DetailTarget.Merchant(name) }
    fun openCategory(id: String) { target = DetailTarget.Category(id) }
    fun close() { target = null }
}

@Composable
private fun DTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailSheet(target: DetailTarget, catMap: Map<String, CatEntity>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sub = MaterialTheme.colorScheme.onSurfaceVariant
    val now = remember { YM.now() }
    val cat = (target as? DetailTarget.Category)?.let { catMap[it.id] }

    val rows by produceState<List<TxEntity>?>(initialValue = null, target) {
        val from = now.shift(-11).start()
        val to = now.end()
        value = withContext(Dispatchers.IO) {
            db.txDao().between(from, to).filter { t ->
                t.type != "transfer" && when (target) {
                    is DetailTarget.Merchant -> t.merchant == target.name
                    is DetailTarget.Category -> t.categoryId == target.id
                }
            }
        }
    }

    val title = when (target) {
        is DetailTarget.Merchant -> target.name
        is DetailTarget.Category -> "${emojiOf(cat?.name)} ${cat?.name ?: "카테고리"}"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)

            val all = rows
            if (all == null) {
                Text("불러오는 중...", color = sub, modifier = Modifier.padding(vertical = 24.dp))
            } else {
                val incomeMode = if (target is DetailTarget.Category) cat?.kind == "income"
                else all.isNotEmpty() && all.all { it.type == "income" }
                val list = all.filter { it.type == if (incomeMode) "income" else "expense" }
                    .sortedByDescending { it.occurredAt }
                val word = if (incomeMode) "수입" else "지출"

                if (list.isEmpty()) {
                    Text("최근 12개월 동안 내역이 없어요", color = sub, modifier = Modifier.padding(vertical = 24.dp))
                } else {
                    val periods = (0..11).map { now.shift(it - 11) }
                    val sums = LongArray(12)
                    for (t in list) {
                        val i = periods.indexOf(ymOf(t.occurredAt))
                        if (i >= 0) sums[i] += t.amount
                    }
                    val total = list.sumOf { it.amount }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DTile("최근 12개월 $word", won(total), Modifier.weight(1f))
                        DTile("이번 기간 $word", won(sums[11]), Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DTile("횟수", "${list.size}회", Modifier.weight(1f))
                        DTile("건당 평균", won(total / list.size), Modifier.weight(1f))
                    }

                    Text("월별 추이", fontWeight = FontWeight.Bold)
                    BarChart(
                        labels = periods.map { "${it.m + 1}" },
                        series = listOf(sums.toList()),
                        colors = listOf(MaterialTheme.colorScheme.primary),
                        height = 130.dp, highlight = 11
                    )

                    if (target is DetailTarget.Category) {
                        val top = list.groupBy { it.merchant }
                            .mapValues { e -> e.value.sumOf { it.amount } }
                            .entries.sortedByDescending { it.value }.take(5)
                        if (top.isNotEmpty()) {
                            Text("가맹점 순위", fontWeight = FontWeight.Bold)
                            top.forEach { (name, sum) ->
                                Column(Modifier.fillMaxWidth().clickable { Detail.openMerchant(name) }) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(name, maxLines = 1, modifier = Modifier.weight(1f))
                                        Text(won(sum), fontWeight = FontWeight.SemiBold)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    AppProgress(sum, top.first().value, color = hexColor(cat?.color))
                                }
                            }
                        }
                    }

                    Text("최근 내역", fontWeight = FontWeight.Bold)
                    val fmt = SimpleDateFormat("M월 d일", Locale.KOREA)
                    list.take(8).forEach { t ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(fmt.format(Date(t.occurredAt)), color = sub, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(64.dp))
                            Text(t.merchant, maxLines = 1, modifier = Modifier.weight(1f))
                            Text(won(t.amount), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}