package com.project.autoledger

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Calendar

@Serializable
data class RecDown(
    val id: String,
    val name: String,
    val amount: Long,
    val type: String,
    @SerialName("category_id") val categoryId: String? = null,
    @SerialName("day_of_month") val dayOfMonth: Int,
    val active: Boolean
)

@Serializable
data class RecEdit(
    val name: String,
    val amount: Long,
    val type: String,
    @SerialName("category_id") val categoryId: String?,
    @SerialName("day_of_month") val dayOfMonth: Int
)

@Serializable
data class RecNew(
    val name: String,
    val amount: Long,
    val type: String,
    @SerialName("category_id") val categoryId: String?,
    @SerialName("day_of_month") val dayOfMonth: Int,
    @SerialName("start_month") val startMonth: String
)

@Serializable
data class ActiveEdit(val active: Boolean)

private data class RecDraft(
    val id: String?,
    val name: String,
    val amount: String,
    val day: String,
    val type: String,
    val categoryId: String?
)

/** 이번 달 날짜가 아직 안 지났으면 이번 달부터, 지났으면 다음 달부터 등록 */
private fun startMonthFor(day: Int): String {
    val now = Calendar.getInstance()
    val last = now.getActualMaximum(Calendar.DAY_OF_MONTH)
    val start = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1)
        if (minOf(day, last) < now.get(Calendar.DAY_OF_MONTH)) add(Calendar.MONTH, 1)
    }
    return "%04d-%02d-01".format(start.get(Calendar.YEAR), start.get(Calendar.MONTH) + 1)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurringForm(
    draft: RecDraft,
    cats: List<CatEntity>,
    onDismiss: () -> Unit,
    onSave: (RecDraft) -> Unit
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var type by remember { mutableStateOf(draft.type) }
    var name by remember { mutableStateOf(draft.name) }
    var amount by remember { mutableStateOf(draft.amount) }
    var day by remember { mutableStateOf(draft.day) }
    var categoryId by remember { mutableStateOf(draft.categoryId) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (draft.id == null) "반복 지출 추가" else "반복 지출 수정",
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = type == "expense", onClick = { type = "expense" }, label = { Text("지출") })
                FilterChip(selected = type == "income", onClick = { type = "income"; categoryId = null }, label = { Text("수입") })
            }
            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("이름 (예: 월세, 넷플릭스)") },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
            AmountField(amount, { amount = it }, "금액")
            OutlinedTextField(
                value = day, onValueChange = { day = it.filter { c -> c.isDigit() }.take(2) },
                label = { Text("매월 며칠 (1~31)") }, singleLine = true,
                supportingText = { Text("31로 하면 짧은 달은 말일에 등록돼요") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
            if (type == "expense") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = categoryId == null, onClick = { categoryId = null }, label = { Text("미분류") })
                    cats.filter { it.kind != "income" }.forEach { c ->
                        FilterChip(
                            selected = categoryId == c.id, onClick = { categoryId = c.id },
                            label = { Text("${emojiOf(c.name)} ${c.name}") }
                        )
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            GradientButton(
                text = "저장", modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val a = amount.toLongOrNull() ?: 0L
                    val d = day.toIntOrNull() ?: 0
                    when {
                        name.isBlank() -> error = "이름을 입력해 주세요"
                        a <= 0L -> error = "금액을 입력해 주세요"
                        d !in 1..31 -> error = "날짜는 1~31 사이로 입력해 주세요"
                        else -> onSave(draft.copy(name = name.trim(), amount = amount, day = day, type = type, categoryId = categoryId))
                    }
                }
            )
        }
    }
}

@Composable
fun RecurringPane(cats: List<CatEntity>, catMap: Map<String, CatEntity>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<RecDown>?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var form by remember { mutableStateOf<RecDraft?>(null) }
    var deleting by remember { mutableStateOf<RecDown?>(null) }
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    fun load() {
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    Supa.client.from("recurring")
                        .select(Columns.list("id", "name", "amount", "type", "category_id", "day_of_month", "active")) {
                            order("created_at", Order.ASCENDING)
                        }.decodeList<RecDown>()
                }
            }
            r.onSuccess { items = it; msg = null }
            r.onFailure {
                msg = "불러오지 못했어요. 인터넷 연결을 확인해 주세요"
                if (items == null) items = emptyList()
            }
        }
    }

    fun write(afterRun: Boolean = false, block: suspend () -> Unit) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    block()
                    // 저장 직후 오늘까지 등록됐어야 할 반복 지출을 내역으로 만듦
                    if (afterRun) Supa.client.postgrest.rpc("run_recurring")
                }.isSuccess
            }
            msg = if (ok) null else "저장하지 못했어요. 인터넷 연결을 확인해 주세요"
            if (ok && afterRun) SyncWorker.enqueue(ctx)
            load()
        }
    }

    LaunchedEffect(Unit) { load() }

    val monthly = items.orEmpty().filter { it.active && it.type == "expense" }.sumOf { it.amount }

    LazyColumn(
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("월세·구독료처럼 매달 나가는 돈을 자동 등록해요", style = MaterialTheme.typography.bodySmall, color = sub, modifier = Modifier.weight(1f))
                Button(
                    onClick = { form = RecDraft(null, "", "", "", "expense", null) },
                    shape = RoundedCornerShape(50)
                ) { Text("+ 추가") }
            }
        }
        msg?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }

        if (monthly > 0) {
            item {
                AppCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("매달 나가는 반복 지출", color = sub, style = MaterialTheme.typography.bodyMedium)
                        Text(won(monthly), fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }

        val list = items
        if (list == null) {
            item { Text("불러오는 중...", color = sub, modifier = Modifier.padding(24.dp)) }
        } else if (list.isEmpty() && msg == null) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🔁", style = MaterialTheme.typography.headlineMedium)
                    Text("등록한 반복 항목이 없어요", color = sub)
                }
            }
        } else {
            item {
                AppCard {
                    list.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        val c = r.categoryId?.let { catMap[it] }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                Modifier.weight(1f).clickable {
                                    form = RecDraft(r.id, r.name, r.amount.toString(), r.dayOfMonth.toString(), r.type, r.categoryId)
                                },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CategoryBadge(
                                    if (r.type == "income") "💰" else emojiOf(c?.name),
                                    hexColor(c?.color), 40.dp
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        r.name, maxLines = 1, fontWeight = FontWeight.Medium,
                                        color = if (r.active) MaterialTheme.colorScheme.onSurface else sub
                                    )
                                    Text(
                                        "매월 ${r.dayOfMonth}일 · ${if (r.type == "income") "+" else "-"}${won(r.amount)}",
                                        style = MaterialTheme.typography.bodySmall, color = sub
                                    )
                                }
                            }
                            Switch(
                                checked = r.active,
                                onCheckedChange = { on ->
                                    write(afterRun = on) {
                                        Supa.client.from("recurring").update(ActiveEdit(on)) { filter { eq("id", r.id) } }
                                    }
                                }
                            )
                            TextButton(onClick = { deleting = r }) {
                                Text("삭제", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    form?.let { d ->
        RecurringForm(
            draft = d, cats = cats,
            onDismiss = { form = null },
            onSave = { v ->
                form = null
                val a = v.amount.toLongOrNull() ?: 0L
                val day = v.day.toIntOrNull() ?: 1
                val cat = if (v.type == "expense") v.categoryId else null
                write(afterRun = true) {
                    if (v.id == null) {
                        Supa.client.from("recurring").insert(RecNew(v.name, a, v.type, cat, day, startMonthFor(day)))
                    } else {
                        Supa.client.from("recurring").update(RecEdit(v.name, a, v.type, cat, day)) {
                            filter { eq("id", v.id) }
                        }
                    }
                }
            }
        )
    }

    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("반복 설정을 삭제할까요?") },
            text = { Text("'${r.name}'의 이미 등록된 내역은 그대로 남고, 앞으로 새로 등록되지 않아요.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    write { Supa.client.from("recurring").delete { filter { eq("id", r.id) } } }
                }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("취소") } }
        )
    }
}