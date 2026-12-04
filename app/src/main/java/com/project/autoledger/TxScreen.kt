package com.project.autoledger

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.UUID
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics

private val Amber: Color @Composable get() = if (isAppDark()) Color(0xFFFBBF24) else Color(0xFFB45309)
private val Blue: Color @Composable get() = if (isAppDark()) Color(0xFF60A5FA) else Color(0xFF2563EB)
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

    suspend fun bulkCategory(ctx: Context, ids: List<String>, cat: String?) {
        AppDb.get(ctx).txDao().setCategory(ids, cat, System.currentTimeMillis())
        SyncWorker.enqueue(ctx)
        WidgetUpdater.refresh(ctx)
    }

    suspend fun bulkDelete(ctx: Context, ids: List<String>, deleted: Boolean) {
        AppDb.get(ctx).txDao().setDeletedMany(ids, deleted, System.currentTimeMillis())
        SyncWorker.enqueue(ctx)
        WidgetUpdater.refresh(ctx)
    }

    suspend fun bulkType(ctx: Context, ids: List<String>, type: String) {
        AppDb.get(ctx).txDao().setType(ids, type, System.currentTimeMillis())
        SyncWorker.enqueue(ctx)
        WidgetUpdater.refresh(ctx)
    }
}

@Composable
fun TxRow(
    tx: TxEntity,
    cat: CatEntity?,
    selectMode: Boolean = false,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val income = tx.type == "income"
    val transfer = tx.type == "transfer"
    val tags = tx.tags.split(",").filter { it.isNotBlank() }
    val primary = MaterialTheme.colorScheme.primary

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) primary.copy(alpha = 0.1f) else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { if (selectMode) this.selected = selected }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectMode) {
            Box(
                Modifier
                    .padding(start = 4.dp, end = 10.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (selected) primary else Color.Transparent)
                    .border(
                        2.dp,
                        if (selected) primary else MaterialTheme.colorScheme.outline,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) Text(
                    "✓",
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        CategoryBadge(
            if (transfer) "🔁" else if (income) (cat?.let { emojiOf(it.name) } ?: "💰") else emojiOf(
                cat?.name
            ),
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
                Text(
                    fmtTime(tx.occurredAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = sub
                )
                if (transfer) {
                    Text("이체", style = MaterialTheme.typography.bodySmall, color = sub)
                } else if (!income) {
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
                    tags.joinToString(" ") { "#$it" },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = primary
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
private fun SelectionBar(
    count: Int,
    cats: List<CatEntity>,
    onCategory: (String?) -> Unit,
    onType: (String) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menu by remember { mutableStateOf(false) }
    val fg = MaterialTheme.colorScheme.inverseOnSurface

    Surface(
        modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        shadowElevation = 8.dp
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${count}개", Modifier
                    .padding(horizontal = 8.dp)
                    .weight(1f),
                color = fg, fontWeight = FontWeight.SemiBold
            )
            Box {
                TextButton(onClick = { menu = true }, enabled = count > 0) {
                    Text(
                        "분류 ▾",
                        color = fg
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("미분류로") },
                        onClick = { menu = false; onCategory(null) })
                    cats.filter { it.kind != "income" }.forEach { c ->
                        DropdownMenuItem(
                            text = { Text("${emojiOf(c.name)} ${c.name}") },
                            onClick = { menu = false; onCategory(c.id) }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("🔁 이체로 표시") },
                        onClick = { menu = false; onType("transfer") })
                    DropdownMenuItem(
                        text = { Text("이체 표시 해제") },
                        onClick = { menu = false; onType("expense") })
                }
            }
            TextButton(onClick = onDelete, enabled = count > 0) {
                Text(
                    "삭제",
                    color = Color(0xFFFCA5A5)
                )
            }
            TextButton(onClick = onCancel) { Text("취소", color = fg) }
        }
    }
}

@Composable
fun TxScreen(
    ym: YM,
    onMonth: (YM) -> Unit,
    txs: List<TxEntity>,
    cats: List<CatEntity>,
    catMap: Map<String, CatEntity>,
    filter: String,
    onFilter: (String) -> Unit,
    selectMode: Boolean,
    onSelectMode: (Boolean) -> Unit,
    onOpen: (TxEntity) -> Unit,
    onBulkCategory: (List<String>, String?) -> Unit,
    onBulkDelete: (List<String>) -> Unit,
    onBulkType: (List<String>, String) -> Unit,
    onSwipeDelete: (TxEntity) -> Unit,
    onSwipeCategory: (TxEntity) -> Unit
) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf("list") }
    var span by rememberSaveable { mutableStateOf("month") }   // month 또는 all
    var day by rememberSaveable { mutableIntStateOf(-1) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var showAdv by rememberSaveable { mutableStateOf(false) }
    var fromMs by rememberSaveable { mutableLongStateOf(0L) }   // 0이면 제한 없음
    var toMs by rememberSaveable { mutableLongStateOf(0L) }     // 그 날 0시, 0이면 제한 없음
    var minAmt by rememberSaveable { mutableStateOf("") }
    var maxAmt by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("date") }     // date, old, big, small


    LaunchedEffect(ym) { day = -1 }
    LaunchedEffect(selectMode) { if (!selectMode) selected = emptySet() }

    // 전체 기간 검색: 폰에 저장된 모든 달에서 찾음
    val allMode = span == "all" && mode == "list"
    val kwDb = remember(query) { query.trim().removePrefix("#").replace("%", "").replace("_", "") }
    val minV = minAmt.toLongOrNull() ?: 0L
    val maxV = maxAmt.toLongOrNull() ?: Long.MAX_VALUE
    val fromV = fromMs
    val toV = if (toMs > 0L) toMs + 86_400_000L else Long.MAX_VALUE
    val allFlow = remember(allMode, kwDb, fromV, toV, minV, maxV) {
        if (allMode) db.txDao()
            .searchAdv(kwDb, fromV, toV, minV, maxV) else emptyFlow<List<TxEntity>>()
    }
    val allTxs by allFlow.collectAsState(initial = emptyList())
    val source = if (allMode) allTxs else txs

    val list = remember(source, filter, query, catMap, fromV, toV, minV, maxV, sort) {
        val kw = query.trim().removePrefix("#").lowercase()
        val base = source.filter { t ->
            when (filter) {
                "expense" -> t.type == "expense"
                "income" -> t.type == "income"
                "transfer" -> t.type == "transfer"
                "uncat" -> t.type == "expense" && (t.categoryId == null || catMap[t.categoryId] == null)
                else -> true
            } && (kw.isEmpty() ||
                    t.merchant.lowercase().contains(kw) ||
                    t.memo.lowercase().contains(kw) ||
                    t.tags.lowercase().contains(kw)) &&
                    t.occurredAt >= fromV && t.occurredAt < toV && t.amount in minV..maxV
        }
        when (sort) {
            "old" -> base.sortedBy { it.occurredAt }
            "big" -> base.sortedByDescending { it.amount }
            "small" -> base.sortedBy { it.amount }
            else -> base
        }
    }
    val flat = sort == "big" || sort == "small"
    val groups = remember(list) { list.groupBy { startOfDay(it.occurredAt) }.toList() }
    val spend = remember(list) { list.filter { it.type == "expense" }.sumOf { it.amount } }

    fun toggle(id: String) {
        selected = if (id in selected) selected - id else selected + id
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, if (selectMode) 140.dp else 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!allMode) item { MonthBar(ym, onMonth) }

            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == "list",
                            onClick = { mode = "list" },
                            label = { Text("목록") }
                        )
                        FilterChip(
                            selected = mode == "calendar",
                            onClick = { mode = "calendar"; span = "month"; onSelectMode(false) },
                            label = { Text("달력") }
                        )
                    }
                    if (mode == "list") {
                        TextButton(onClick = { onSelectMode(!selectMode) }) {
                            Text(if (selectMode) "완료" else "선택")
                        }
                    }
                }
            }

            if (mode == "list") {
                item {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        placeholder = { Text("가맹점, 메모, #태그 검색") },
                        singleLine = true, shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = span == "month",
                            onClick = { span = "month" },
                            label = { Text("이번 기간") })
                        FilterChip(
                            selected = span == "all",
                            onClick = { span = "all" },
                            label = { Text("전체 기간") })
                        Spacer(Modifier.width(4.dp))
                        listOf(
                            "all" to "전체", "expense" to "지출", "income" to "수입",
                            "uncat" to "미분류", "transfer" to "이체"
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = filter == key, onClick = { onFilter(key) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
                item {
                    val active = listOf(
                        fromMs > 0L,
                        toMs > 0L,
                        minAmt.isNotEmpty(),
                        maxAmt.isNotEmpty(),
                        sort != "date"
                    )
                        .count { it }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { showAdv = !showAdv }) {
                            Text((if (showAdv) "상세 필터 닫기" else "상세 필터") + if (active > 0) " ($active)" else "")
                        }
                        if (showAdv) {
                            AppCard {
                                Text("기간", style = MaterialTheme.typography.labelLarge)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = { pickDate(ctx, fromMs) { fromMs = it } },
                                        shape = RoundedCornerShape(14.dp)
                                    ) { Text(if (fromMs > 0L) dayLabelY(fromMs) else "시작일") }
                                    Text("~")
                                    OutlinedButton(
                                        onClick = { pickDate(ctx, toMs) { toMs = it } },
                                        shape = RoundedCornerShape(14.dp)
                                    ) { Text(if (toMs > 0L) dayLabelY(toMs) else "종료일") }
                                    if (fromMs > 0L || toMs > 0L) {
                                        TextButton(onClick = {
                                            fromMs = 0L; toMs = 0L
                                        }) { Text("지우기") }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Text("금액", style = MaterialTheme.typography.labelLarge)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AmountField(minAmt, { minAmt = it }, "최소", Modifier.weight(1f))
                                    AmountField(maxAmt, { maxAmt = it }, "최대", Modifier.weight(1f))
                                }
                                Spacer(Modifier.height(10.dp))
                                Text("정렬", style = MaterialTheme.typography.labelLarge)
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        "date" to "최신순", "old" to "오래된 순",
                                        "big" to "금액 큰 순", "small" to "금액 작은 순"
                                    ).forEach { (k, label) ->
                                        FilterChip(
                                            selected = sort == k,
                                            onClick = { sort = k },
                                            label = { Text(label) })
                                    }
                                }
                                TextButton(onClick = {
                                    fromMs = 0L; toMs = 0L; minAmt = ""; maxAmt = ""; sort = "date"
                                }) { Text("필터 초기화") }
                            }
                        }
                    }
                }
                item {
                    Text(
                        "${list.size}건 · 지출 ${won(spend)}" +
                                if (allMode && allTxs.size >= 500) " · 최근 500건까지 보여줘요" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (list.isEmpty()) {
                    item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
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

                if (flat) {
                    item(key = "flat") {
                        AppCard {
                            list.take(300).forEachIndexed { i, t ->
                                key(t.id) {
                                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    val c = t.categoryId?.let { catMap[it] }
                                    Text(
                                        dayLabelY(t.occurredAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                    if (selectMode) {
                                        TxRow(
                                            t,
                                            c,
                                            selectMode = true,
                                            selected = t.id in selected
                                        ) { toggle(t.id) }
                                    } else {
                                        SwipeTxRow(
                                            t, c,
                                            onClick = { onOpen(t) },
                                            onDelete = { onSwipeDelete(t) },
                                            onCategory = { onSwipeCategory(t) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else groups.forEach { (dayStart, items) ->
                    item(key = dayStart) {
                        AppCard {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    if (allMode) dayLabelY(dayStart) else dayLabel(dayStart),
                                    style = MaterialTheme.typography.labelLarge,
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
                                key(t.id) {
                                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    val c = t.categoryId?.let { catMap[it] }
                                    if (selectMode) {
                                        TxRow(
                                            t,
                                            c,
                                            selectMode = true,
                                            selected = t.id in selected
                                        ) { toggle(t.id) }
                                    } else {
                                        SwipeTxRow(
                                            t, c,
                                            onClick = { onOpen(t) },
                                            onDelete = { onSwipeDelete(t) },
                                            onCategory = { onSwipeCategory(t) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                item { CalendarGrid(ym, txs, day) { day = if (day == it) -1 else it } }

                if (day >= 0) {
                    val dayTxs = txs.filter { dayIdx(it.occurredAt, ym.start()) == day }
                    val dayMs = Calendar.getInstance().apply {
                        timeInMillis = ym.start()
                        add(Calendar.DAY_OF_YEAR, day)
                    }.timeInMillis
                    item {
                        AppCard {
                            Text(dayLabel(dayMs), fontWeight = FontWeight.Bold)
                            if (dayTxs.isEmpty()) {
                                Text(
                                    "이 날은 내역이 없어요",
                                    modifier = Modifier.padding(vertical = 20.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                dayTxs.forEachIndexed { i, t ->
                                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    TxRow(t, t.categoryId?.let { catMap[it] }) { onOpen(t) }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (selectMode) {
            SelectionBar(
                count = selected.size,
                cats = cats,
                onCategory = { catId ->
                    // 카테고리는 지출에만 의미가 있어서 지출 건만 바꿈
                    val ids =
                        source.filter { it.id in selected && it.type == "expense" }.map { it.id }
                    if (ids.isNotEmpty()) onBulkCategory(ids, catId)
                    onSelectMode(false)
                },
                onType = { type ->
                    onBulkType(selected.toList(), type)
                    onSelectMode(false)
                },
                onDelete = {
                    onBulkDelete(selected.toList())
                    onSelectMode(false)
                },
                onCancel = { onSelectMode(false) },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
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
    onDelete: (TxEntity) -> Unit,
    draft: TxForm? = null,
    hint: String? = null
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDb.get(ctx) }
    val favs by db.favDao().all().collectAsState(initial = emptyList())

    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var type by remember { mutableStateOf(tx?.type ?: draft?.type ?: "expense") }
    var amountText by remember {
        mutableStateOf(
            tx?.amount?.toString() ?: draft?.amount?.takeIf { it > 0L }?.toString() ?: ""
        )
    }
    var merchant by remember {
        mutableStateOf(tx?.merchant?.takeIf { it != "확인 필요" } ?: draft?.merchant ?: "")
    }
    var categoryId by remember { mutableStateOf(tx?.categoryId ?: draft?.categoryId) }
    var occurred by remember {
        mutableLongStateOf(
            tx?.occurredAt ?: draft?.occurredAt ?: System.currentTimeMillis()
        )
    }
    var memo by remember { mutableStateOf(tx?.memo ?: draft?.memo ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (tx == null) "내역 추가" else "내역 수정",
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
            )
            if (!hint.isNullOrBlank()) {
                Text(
                    hint, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp)
                )
            }

            if (tx == null && favs.isNotEmpty()) {
                Text(
                    "⭐ 자주 쓰는 지출", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(favs, key = { it.id }) { f ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                type = f.type
                                amountText = f.amount.toString()
                                merchant = f.merchant
                                categoryId = f.categoryId
                                occurred = System.currentTimeMillis()
                                error = null
                                note = null
                            },
                            label = { Text("${f.merchant} ${shortWon(f.amount)}") },
                            trailingIcon = {
                                Text(
                                    "×",
                                    modifier = Modifier
                                        .clickable {
                                            scope.launch { Favs.remove(ctx, f.id) }
                                        }
                                        .padding(start = 4.dp, end = 2.dp)
                                )
                            }
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = type == "expense",
                    onClick = { type = "expense"; categoryId = null },
                    label = { Text("지출") })
                FilterChip(
                    selected = type == "income",
                    onClick = { type = "income"; categoryId = null },
                    label = { Text("수입") })
                FilterChip(
                    selected = type == "transfer",
                    onClick = { type = "transfer"; categoryId = null },
                    label = { Text("이체") })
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
                    items(
                        cats.filter { (type == "income") == (it.kind == "income") },
                        key = { it.id }) { c ->
                        FilterChip(
                            selected = categoryId == c.id, onClick = { categoryId = c.id },
                            label = { Text("${emojiOf(c.name)} ${c.name}") }
                        )
                    }
                }
            }
            if (tx != null && tx.type != "transfer" && tx.merchant != "확인 필요") {
                TextButton(onClick = { onDismiss(); Detail.openMerchant(tx.merchant) }) { Text("이 가맹점 상세 보기") }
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

            if (type != "transfer") {
                TextButton(
                    onClick = {
                        val amt = amountText.toLongOrNull() ?: 0L
                        if (amt <= 0L || merchant.isBlank()) {
                            note = null
                            error = "금액과 내용을 먼저 입력해 주세요"
                        } else {
                            error = null
                            scope.launch {
                                val r = Favs.add(ctx, merchant.trim(), amt, type, categoryId)
                                if (r == null) note = "즐겨찾기에 저장했어요" else {
                                    note = null; error = r
                                }
                            }
                        }
                    }
                ) { Text("⭐ 즐겨찾기로 저장") }
            }

            error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            note?.let {
                Text(it, color = Color(0xFF16A34A), style = MaterialTheme.typography.bodySmall)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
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
                                TxForm(
                                    type,
                                    amt,
                                    merchant.trim(),
                                    categoryId,
                                    occurred,
                                    memo.trim()
                                )
                            )
                        }
                    }
                )
            }
        }
    }
}

private fun pickDate(ctx: Context, initial: Long, onPick: (Long) -> Unit) {
    val c = Calendar.getInstance().apply { if (initial > 0L) timeInMillis = initial }
    android.app.DatePickerDialog(
        ctx,
        { _, y, m, d ->
            onPick(Calendar.getInstance().apply { clear(); set(y, m, d, 0, 0, 0) }.timeInMillis)
        },
        c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)
    ).show()
}