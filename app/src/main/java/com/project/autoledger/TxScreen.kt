package com.project.autoledger

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.postgrest.from
import java.util.UUID

private val Amber = Color(0xFFD97706)
private val Blue = Color(0xFF3B82F6)

data class TxForm(
    val type: String,
    val amount: Long,
    val merchant: String,
    val categoryId: String?,
    val occurredAt: Long,
    val memo: String
)

object TxActions {
    suspend fun save(ctx: Context, existing: TxEntity?, f: TxForm) {
        val dao = AppDb.get(ctx).txDao()
        val now = System.currentTimeMillis()
        val cat = if (f.type == "transfer") null else f.categoryId

        if (existing == null) {
            val id = UUID.randomUUID().toString()
            dao.insert(
                TxEntity(
                    id = id, amount = f.amount, type = f.type, merchant = f.merchant,
                    cardName = "", occurredAt = f.occurredAt, dedupeHash = "manual-$id",
                    categoryId = cat, memo = f.memo, source = "manual", editedAt = now
                )
            )
        } else {
            dao.upsert(
                existing.copy(
                    amount = f.amount, type = f.type, merchant = f.merchant,
                    categoryId = cat, occurredAt = f.occurredAt, memo = f.memo,
                    synced = false, editedAt = now
                )
            )
        }
        SyncWorker.enqueue(ctx)
        WidgetUpdater.refresh(ctx)

        // 카테고리를 새로 지정했다면 자동 분류 규칙으로 저장 (인터넷이 안 되면 건너뜀)
        if (cat != null && cat != existing?.categoryId && f.merchant != "확인 필요") {
            runCatching {
                Supa.client.from("category_rules").upsert(RuleUp(f.merchant, cat)) {
                    onConflict = "user_id,keyword"
                }
            }
        }
    }

    suspend fun setDeleted(ctx: Context, id: String, deleted: Boolean) {
        AppDb.get(ctx).txDao().setDeleted(id, deleted, System.currentTimeMillis())
        SyncWorker.enqueue(ctx)
        WidgetUpdater.refresh(ctx)
    }
}

@Composable
fun TxRow(tx: TxEntity, cat: CatEntity?, onClick: () -> Unit) {
    val income = tx.type == "income"
    val transfer = tx.type == "transfer"
    val tags = tx.tags.split(",").filter { it.isNotBlank() }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryBadge(
            if (transfer) "🔁" else if (income) (cat?.let { emojiOf(it.name) } ?: "💰") else emojiOf(cat?.name),
            if (transfer) Color(0xFF9CA3AF) else hexColor(cat?.color)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                tx.merchant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val sub = MaterialTheme.colorScheme.onSurfaceVariant
                Text(fmtTime(tx.occurredAt), style = MaterialTheme.typography.bodySmall, color = sub)
                if (!income && !transfer) {
                    Text(
                        cat?.name ?: "미분류", style = MaterialTheme.typography.bodySmall,
                        color = if (cat == null) Amber else sub
                    )
                }
                if (tx.source == "manual") {
                    Text("직접", style = MaterialTheme.typography.bodySmall, color = sub)
                }
                if (!tx.synced) {
                    Text("↑대기", style = MaterialTheme.typography.bodySmall, color = sub)
                }
            }
            if (tags.isNotEmpty()) {
                Text(
                    tags.joinToString(" ") { "#$it" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            (if (income) "+" else if (transfer) "" else "-") + won(tx.amount),
            fontWeight = FontWeight.SemiBold,
            color = if (income) Blue else if (transfer) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun TxScreen(
    ym: YM,
    onMonth: (YM) -> Unit,
    txs: List<TxEntity>,
    catMap: Map<String, CatEntity>,
    filter: String,
    onFilter: (String) -> Unit,
    onOpen: (TxEntity) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }

    val list = remember(txs, filter, query) {
        val kw = query.trim().removePrefix("#").lowercase()
        txs.filter { t ->
            when (filter) {
                "expense" -> t.type == "expense"
                "income" -> t.type == "income"
                "uncat" -> t.type == "expense" && (t.categoryId == null || catMap[t.categoryId] == null)
                else -> true
            } && (kw.isEmpty() ||
                    t.merchant.lowercase().contains(kw) ||
                    t.memo.lowercase().contains(kw) ||
                    t.tags.lowercase().contains(kw))
        }
    }
    val groups = remember(list) { list.groupBy { startOfDay(it.occurredAt) }.toList() }
    val spend = remember(list) { list.filter { it.type == "expense" }.sumOf { it.amount } }

    LazyColumn(
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { MonthBar(ym, onMonth) }
        item {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("가맹점, 메모, #태그 검색") },
                singleLine = true, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("all" to "전체", "expense" to "지출", "income" to "수입", "uncat" to "미분류")
                    .forEach { (key, label) ->
                        FilterChip(
                            selected = filter == key, onClick = { onFilter(key) },
                            label = { Text(label) }
                        )
                    }
            }
        }
        item {
            Text(
                "${list.size}건 · 지출 ${won(spend)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (list.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("🔍", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "조건에 맞는 내역이 없어요",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        groups.forEach { (day, items) ->
            item(key = day) {
                AppCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            dayLabel(day), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val s = items.filter { it.type == "expense" }.sumOf { it.amount }
                        if (s > 0) {
                            Text(
                                "-${won(s)}", style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        TxRow(t, t.categoryId?.let { catMap[it] }) { onOpen(t) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TxEditor(
    tx: TxEntity?,
    cats: List<CatEntity>,
    onDismiss: () -> Unit,
    onSave: (TxForm) -> Unit,
    onDelete: (TxEntity) -> Unit
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var type by remember { mutableStateOf(tx?.type ?: "expense") }
    var amountText by remember { mutableStateOf(tx?.amount?.toString() ?: "") }
    var merchant by remember { mutableStateOf(tx?.merchant?.takeIf { it != "확인 필요" } ?: "") }
    var categoryId by remember { mutableStateOf(tx?.categoryId) }
    var occurred by remember { mutableLongStateOf(tx?.occurredAt ?: System.currentTimeMillis()) }
    var memo by remember { mutableStateOf(tx?.memo ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (tx == null) "내역 추가" else "내역 수정",
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = type == "expense", onClick = { type = "expense"; categoryId = null }, label = { Text("지출") })
                FilterChip(selected = type == "income", onClick = { type = "income"; categoryId = null }, label = { Text("수입") })
                FilterChip(selected = type == "transfer", onClick = { type = "transfer"; categoryId = null }, label = { Text("이체") })
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { v -> amountText = v.filter { it.isDigit() }.take(12) },
                label = { Text("금액") }, suffix = { Text("원") }, singleLine = true,
                supportingText = {
                    amountText.toLongOrNull()?.let { Text(won(it)) }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = merchant, onValueChange = { merchant = it },
                label = { Text("가맹점 / 내용") }, singleLine = true,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )

            if (type != "transfer") {
                Text(
                    "카테고리", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = categoryId == null, onClick = { categoryId = null },
                            label = { Text("미분류") }
                        )
                    }
                    items(cats.filter { (type == "income") == (it.kind == "income") }, key = { it.id }) { c ->
                        FilterChip(
                            selected = categoryId == c.id, onClick = { categoryId = c.id },
                            label = { Text("${emojiOf(c.name)} ${c.name}") }
                        )
                    }
                }
            }

            Text(
                "날짜 · ${fmtDateTime(occurred)}", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val diff = dayDiff(occurred)
                listOf(0 to "오늘", 1 to "어제", 2 to "그저께").forEach { (n, label) ->
                    FilterChip(
                        selected = diff == n,
                        onClick = { occurred = shiftToDaysAgo(occurred, n) },
                        label = { Text(label) }
                    )
                }
            }

            OutlinedTextField(
                value = memo, onValueChange = { memo = it },
                label = { Text("메모 (선택)") }, singleLine = true,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (tx != null) {
                    OutlinedButton(
                        onClick = { onDelete(tx) },
                        modifier = Modifier.height(52.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("삭제", color = MaterialTheme.colorScheme.error) }
                }
                GradientButton(
                    text = "저장", modifier = Modifier.weight(1f),
                    onClick = {
                        val amt = amountText.toLongOrNull() ?: 0L
                        when {
                            amt <= 0L -> error = "금액을 입력해 주세요"
                            merchant.isBlank() -> error = "가맹점 또는 내용을 입력해 주세요"
                            else -> onSave(
                                TxForm(type, amt, merchant.trim(), categoryId, occurred, memo.trim())
                            )
                        }
                    }
                )
            }
        }
    }
}