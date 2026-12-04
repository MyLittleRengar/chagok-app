package com.project.autoledger

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class BudgetUp(val key: String, val amount: Long)

@Composable
fun AmountField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(12)) },
        label = { Text(label) }, suffix = { Text("원") }, singleLine = true,
        supportingText = { value.toLongOrNull()?.let { Text(won(it)) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun PlanScreen(
    ym: YM,
    onMonth: (YM) -> Unit,
    txs: List<TxEntity>,
    cats: List<CatEntity>,
    catMap: Map<String, CatEntity>,
    budgets: List<BudgetEntity>
) {
    var sub by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("예산", "저축 목표", "반복 지출", "예정표", "자산").forEachIndexed { i, label ->
                FilterChip(selected = sub == i, onClick = { sub = i }, label = { Text(label) })
            }
        }
        when (sub) {
            0 -> BudgetPane(ym, onMonth, txs, cats, budgets)
            1 -> GoalsPane()
            2 -> RecurringPane(cats, catMap)
            3 -> SchedulePane(ym, onMonth, txs, budgets)
            else -> AssetsPane()
        }
    }
}

@Composable
private fun BudgetPane(
    ym: YM,
    onMonth: (YM) -> Unit,
    txs: List<TxEntity>,
    cats: List<CatEntity>,
    budgets: List<BudgetEntity>
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDb.get(ctx) }
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    val expCats = remember(cats) { cats.filter { it.kind != "income" } }
    val limits = remember(budgets) { budgets.associate { it.key to it.amount } }
    val spentBy = remember(txs) {
        val m = HashMap<String, Long>()
        for (t in txs) {
            if (t.type != "expense") continue
            t.categoryId?.let { m[it] = (m[it] ?: 0L) + t.amount }
        }
        m
    }
    val spent = remember(txs) { txs.filter { it.type == "expense" }.sumOf { it.amount } }
    val total = limits["total"] ?: 0L
    val isCurrent = ym == YM.now()
    val leftDays = if (isCurrent) (ym.daysIn() - dayIdx(System.currentTimeMillis(), ym.start())).coerceAtLeast(1) else 0

    var edit by remember { mutableStateOf<Pair<String, String>?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }

    fun save(key: String, amt: Long) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (amt > 0) {
                        Supa.client.from("budgets").upsert(BudgetUp(key, amt)) { onConflict = "user_id,key" }
                        db.budgetDao().insertAll(listOf(BudgetEntity(key, amt)))
                    } else {
                        Supa.client.from("budgets").delete { filter { eq("key", key) } }
                        db.budgetDao().delete(key)
                    }
                }.isSuccess
            }
            msg = if (ok) null else "저장하지 못했어요. 인터넷 연결을 확인해 주세요"
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { MonthBar(ym, onMonth) }

        item {
            AppCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("월 전체 예산", fontWeight = FontWeight.Bold)
                    Text(
                        if (total > 0) "수정" else "설정하기",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { edit = "total" to "월 전체 예산" }
                    )
                }
                if (total > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(won(spent), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                    Text("/ ${won(total)}", style = MaterialTheme.typography.bodySmall, color = sub)
                    Spacer(Modifier.height(10.dp))
                    AppProgress(spent, total)
                    Spacer(Modifier.height(8.dp))
                    val remain = total - spent
                    Text(
                        if (remain >= 0) "${won(remain)} 남았어요" else "${won(-remain)} 초과했어요",
                        color = if (remain < 0) MaterialTheme.colorScheme.error else sub,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (isCurrent && remain > 0) {
                        Text(
                            "하루 ${won(remain / leftDays)} 사용 가능",
                            style = MaterialTheme.typography.bodySmall, color = sub
                        )
                    }
                } else {
                    Text(
                        "한 달에 쓸 금액을 정해 두면 진행률과 남은 금액을 보여드려요.",
                        modifier = Modifier.padding(top = 8.dp), color = sub,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        msg?.let {
            item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }

        item {
            AppCard {
                Text("카테고리별 예산", fontWeight = FontWeight.Bold)
                Text(
                    "이번 달만 조정하거나 남은 예산을 이월하는 설정은 웹에서 할 수 있어요.",
                    style = MaterialTheme.typography.bodySmall, color = sub,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                )
                expCats.forEachIndexed { i, c ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val limit = limits[c.id] ?: 0L
                    val used = spentBy[c.id] ?: 0L
                    Column(
                        Modifier.fillMaxWidth().clickable { edit = c.id to c.name }.padding(vertical = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CategoryBadge(emojiOf(c.name), hexColor(c.color), 38.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, fontWeight = FontWeight.Medium)
                                Text(
                                    if (limit > 0) "${won(used)} / ${won(limit)}" else "${won(used)} 사용 · 예산 없음",
                                    style = MaterialTheme.typography.bodySmall, color = sub
                                )
                            }
                            if (limit > 0) {
                                Text(
                                    "${used * 100 / limit}%", fontWeight = FontWeight.SemiBold,
                                    color = if (used > limit) MaterialTheme.colorScheme.error else sub
                                )
                            }
                        }
                        if (limit > 0) {
                            Spacer(Modifier.height(8.dp))
                            AppProgress(used, limit, color = hexColor(c.color))
                        }
                    }
                }
            }
        }
    }

    edit?.let { (key, name) ->
        var text by remember(key) { mutableStateOf(limits[key]?.takeIf { it > 0 }?.toString() ?: "") }
        AlertDialog(
            onDismissRequest = { edit = null },
            title = { Text(name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("매달 적용되는 기본 예산이에요", style = MaterialTheme.typography.bodySmall, color = sub)
                    AmountField(text, { text = it }, "예산")
                }
            },
            confirmButton = {
                TextButton(onClick = { save(key, text.toLongOrNull() ?: 0L); edit = null }) { Text("저장") }
            },
            dismissButton = {
                Row {
                    if ((limits[key] ?: 0L) > 0) {
                        TextButton(onClick = { save(key, 0L); edit = null }) {
                            Text("삭제", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { edit = null }) { Text("취소") }
                }
            }
        )
    }
}