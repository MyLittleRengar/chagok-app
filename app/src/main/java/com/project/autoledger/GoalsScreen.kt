package com.project.autoledger

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Serializable
data class GoalDown(
    val id: String,
    val name: String,
    @SerialName("target_amount") val targetAmount: Long,
    @SerialName("saved_amount") val savedAmount: Long,
    val deadline: String? = null,
    val emoji: String = "🎯"
)

@Serializable
data class GoalNew(
    val name: String,
    @SerialName("target_amount") val targetAmount: Long,
    @SerialName("saved_amount") val savedAmount: Long,
    val deadline: String?,
    val emoji: String
)

@Serializable
data class GoalSaved(@SerialName("saved_amount") val savedAmount: Long)

private val GOAL_EMOJIS = listOf("🎯", "✈️", "🏠", "🚗", "💻", "📱", "🎁", "💍", "🎓", "🛟", "🏖️", "💰")

/** (기한이 지났는지, 매달 모아야 할 금액) */
private fun monthlyNeed(g: GoalDown): Pair<Boolean, Long>? {
    val remain = g.targetAmount - g.savedAmount
    if (remain <= 0) return null
    val dl = g.deadline?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
    val days = ChronoUnit.DAYS.between(LocalDate.now(), dl)
    if (days <= 0) return true to 0L
    val months = maxOf(1L, (days + 29) / 30)
    return false to (remain + months - 1) / months
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoalForm(
    goal: GoalDown?,
    onDismiss: () -> Unit,
    onSave: (GoalNew) -> Unit,
    onDelete: () -> Unit
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var emoji by remember { mutableStateOf(goal?.emoji ?: "🎯") }
    var name by remember { mutableStateOf(goal?.name ?: "") }
    var target by remember { mutableStateOf(goal?.targetAmount?.toString() ?: "") }
    var saved by remember { mutableStateOf(goal?.savedAmount?.toString() ?: "") }
    var deadline by remember { mutableStateOf(goal?.deadline ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (goal == null) "새 저축 목표" else "목표 수정",
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GOAL_EMOJIS.forEach { e ->
                    FilterChip(selected = emoji == e, onClick = { emoji = e }, label = { Text(e) })
                }
            }
            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("목표 이름 (예: 여행 자금)") },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
            AmountField(target, { target = it }, "목표 금액")
            AmountField(saved, { saved = it }, "지금까지 모은 금액 (선택)")
            OutlinedTextField(
                value = deadline, onValueChange = { deadline = it.take(10) },
                label = { Text("기한 (YYYY-MM-DD, 선택)") }, singleLine = true,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (goal != null) {
                    OutlinedButton(onClick = onDelete, modifier = Modifier.height(52.dp), shape = RoundedCornerShape(16.dp)) {
                        Text("삭제", color = MaterialTheme.colorScheme.error)
                    }
                }
                GradientButton(
                    text = "저장", modifier = Modifier.weight(1f),
                    onClick = {
                        val t = target.toLongOrNull() ?: 0L
                        val dl = deadline.trim()
                        when {
                            name.isBlank() -> error = "목표 이름을 입력해 주세요"
                            t <= 0L -> error = "목표 금액을 입력해 주세요"
                            dl.isNotEmpty() && runCatching { LocalDate.parse(dl) }.isFailure ->
                                error = "기한은 2026-12-31 형식으로 입력해 주세요"
                            else -> onSave(GoalNew(name.trim(), t, saved.toLongOrNull() ?: 0L, dl.ifEmpty { null }, emoji))
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun GoalsPane() {
    val scope = rememberCoroutineScope()
    var goals by remember { mutableStateOf<List<GoalDown>?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var form by remember { mutableStateOf<Pair<Boolean, GoalDown?>?>(null) } // (열림, 수정 대상)
    var deposit by remember { mutableStateOf<GoalDown?>(null) }
    var confirmDelete by remember { mutableStateOf<GoalDown?>(null) }
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    fun load() {
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    Supa.client.from("goals")
                        .select(Columns.list("id", "name", "target_amount", "saved_amount", "deadline", "emoji")) {
                            order("created_at", Order.ASCENDING)
                        }.decodeList<GoalDown>()
                }
            }
            r.onSuccess { goals = it; msg = null }
            r.onFailure {
                msg = "불러오지 못했어요. 인터넷 연결을 확인해 주세요"
                if (goals == null) goals = emptyList()
            }
        }
    }

    fun write(block: suspend () -> Unit) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { block() }.isSuccess }
            msg = if (ok) null else "저장하지 못했어요. 인터넷 연결을 확인해 주세요"
            load()
        }
    }

    LaunchedEffect(Unit) { load() }

    LazyColumn(
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("모으고 싶은 목표를 정하고 기록해요", style = MaterialTheme.typography.bodySmall, color = sub, modifier = Modifier.weight(1f))
                Button(onClick = { form = true to null }, shape = RoundedCornerShape(50)) { Text("+ 목표 추가") }
            }
        }
        msg?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }

        val list = goals
        if (list == null) {
            item { Text("불러오는 중...", color = sub, modifier = Modifier.padding(24.dp)) }
        } else if (list.isEmpty() && msg == null) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🎯", style = MaterialTheme.typography.headlineMedium)
                    Text("아직 저축 목표가 없어요", color = sub)
                }
            }
        }

        items(list ?: emptyList(), key = { it.id }) { g ->
            val done = g.savedAmount >= g.targetAmount
            val need = monthlyNeed(g)
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CategoryBadge(g.emoji, Color(0xFFA5B4FC), 46.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(g.name, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            g.deadline?.let { "$it 까지" } ?: "기한 없음",
                            style = MaterialTheme.typography.bodySmall, color = sub
                        )
                    }
                    TextButton(onClick = { form = true to g }) { Text("수정") }
                }
                Spacer(Modifier.height(8.dp))
                Text(won(g.savedAmount), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                Text("/ ${won(g.targetAmount)}", style = MaterialTheme.typography.bodySmall, color = sub)
                Spacer(Modifier.height(10.dp))
                AppProgress(g.savedAmount, g.targetAmount, color = if (done) Color(0xFF22C55E) else MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (done) "🎉 목표를 달성했어요!"
                    else "${g.savedAmount * 100 / g.targetAmount}% · ${won(g.targetAmount - g.savedAmount)} 남았어요",
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium
                )
                need?.let { (late, per) ->
                    Text(
                        if (late) "기한이 지났어요. 기한을 조정해 보세요." else "기한까지 매달 ${won(per)}씩 모으면 달성해요",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (late) Color(0xFFD97706) else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { deposit = g }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Text("입금 · 출금")
                }
            }
        }
    }

    form?.let { (_, goal) ->
        GoalForm(
            goal = goal,
            onDismiss = { form = null },
            onSave = { dto ->
                form = null
                write {
                    if (goal == null) Supa.client.from("goals").insert(dto)
                    else Supa.client.from("goals").update(dto) { filter { eq("id", goal.id) } }
                }
            },
            onDelete = { confirmDelete = goal; form = null }
        )
    }

    confirmDelete?.let { g ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("목표를 삭제할까요?") },
            text = { Text("'${g.name}' 목표가 삭제돼요.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    write { Supa.client.from("goals").delete { filter { eq("id", g.id) } } }
                }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("취소") } }
        )
    }

    deposit?.let { g ->
        var amt by remember(g.id) { mutableStateOf("") }
        fun apply(sign: Int) {
            val a = amt.toLongOrNull() ?: 0L
            if (a <= 0) return
            val next = maxOf(0L, g.savedAmount + sign * a)
            deposit = null
            write { Supa.client.from("goals").update(GoalSaved(next)) { filter { eq("id", g.id) } } }
        }
        AlertDialog(
            onDismissRequest = { deposit = null },
            title = { Text("${g.emoji} ${g.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("현재 ${won(g.savedAmount)} / 목표 ${won(g.targetAmount)}", style = MaterialTheme.typography.bodySmall, color = sub)
                    AmountField(amt, { amt = it }, "금액")
                    Text("가계부 지출·수입 통계에는 들어가지 않아요.", style = MaterialTheme.typography.bodySmall, color = sub)
                }
            },
            confirmButton = { TextButton(onClick = { apply(1) }) { Text("입금") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { apply(-1) }) { Text("출금") }
                    TextButton(onClick = { deposit = null }) { Text("취소") }
                }
            }
        )
    }
}