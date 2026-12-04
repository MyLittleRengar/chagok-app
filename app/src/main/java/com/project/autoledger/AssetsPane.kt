package com.project.autoledger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data class AccDown(
    val id: String,
    val name: String,
    val kind: String,
    val balance: Long,
    val emoji: String = "🏦"
)

@Serializable
data class SetBalanceArgs(
    @SerialName("p_account") val account: String,
    @SerialName("p_balance") val balance: Long,
    @SerialName("p_date") val date: String
)

private class KindInfo(val label: String, val liability: Boolean, val color: Color)

private val KIND_MAP = mapOf(
    "bank" to KindInfo("은행 계좌", false, Color(0xFF3B82F6)),
    "cash" to KindInfo("현금", false, Color(0xFF22C55E)),
    "invest" to KindInfo("투자·연금", false, Color(0xFF8B5CF6)),
    "other" to KindInfo("기타 자산", false, Color(0xFF14B8A6)),
    "card" to KindInfo("카드 미결제", true, Color(0xFFF97316)),
    "loan" to KindInfo("대출", true, Color(0xFFEF4444))
)

private fun kindOf(k: String) = KIND_MAP[k] ?: KindInfo("기타", false, Color(0xFF9CA3AF))

private suspend fun saveBalance(id: String, amount: Long): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        Supa.client.postgrest.rpc("set_balance", SetBalanceArgs(id, amount, LocalDate.now().toString()))
    }.isSuccess
}

@Composable
fun AssetsPane() {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val scope = rememberCoroutineScope()
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    var accounts by remember { mutableStateOf<List<AccDown>?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<AccDown?>(null) }
    var bulk by remember { mutableStateOf(false) }

    fun load() {
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    Supa.client.from("accounts")
                        .select(Columns.list("id", "name", "kind", "balance", "emoji")) {
                            order("created_at", Order.ASCENDING)
                        }.decodeList<AccDown>()
                }
            }
            r.onSuccess { accounts = it; msg = null }
            r.onFailure {
                msg = "불러오지 못했어요. 인터넷 연결을 확인해 주세요"
                if (accounts == null) accounts = emptyList()
            }
        }
    }
    LaunchedEffect(Unit) { load() }

    // 최근 3개 기간의 월 평균 지출 (비상금 지표용)
    val avgExpense by produceState(initialValue = 0L) {
        value = withContext(Dispatchers.IO) {
            val cur = YM.now()
            db.txDao().between(cur.shift(-3).start(), cur.start())
                .filter { it.type == "expense" }.sumOf { it.amount } / 3
        }
    }

    val list = accounts
    val assets = list.orEmpty().filter { !kindOf(it.kind).liability }.sortedByDescending { it.balance }
    val debts = list.orEmpty().filter { kindOf(it.kind).liability }.sortedByDescending { it.balance }
    val aSum = assets.sumOf { it.balance }
    val dSum = debts.sumOf { it.balance }
    val liquid = list.orEmpty().filter { it.kind == "bank" || it.kind == "cash" }.sumOf { it.balance }
    val months = if (avgExpense > 0) liquid.toDouble() / avgExpense else null

    @Composable
    fun Row2(a: AccDown) {
        val k = kindOf(a.kind)
        Row(
            Modifier.fillMaxWidth().clickable { edit = a }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CategoryBadge(a.emoji, k.color, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.name, maxLines = 1, fontWeight = FontWeight.Medium)
                Text(k.label, style = MaterialTheme.typography.bodySmall, color = sub)
            }
            Text(
                (if (k.liability) "-" else "") + won(a.balance), fontWeight = FontWeight.SemiBold,
                color = if (k.liability) Color(0xFFEA580C) else MaterialTheme.colorScheme.onSurface
            )
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        msg?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }

        if (list == null) {
            item { Text("불러오는 중...", color = sub, modifier = Modifier.padding(24.dp)) }
        } else if (list.isEmpty() && msg == null) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🏦", style = MaterialTheme.typography.headlineMedium)
                    Text("등록한 계정이 없어요", color = sub)
                    Text("웹의 자산 탭에서 계좌나 현금을 추가해 주세요", style = MaterialTheme.typography.bodySmall, color = sub)
                }
            }
        } else if (list.isNotEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(BrandGradient).padding(22.dp)
                ) {
                    Text("순자산", color = Color.White.copy(alpha = 0.8f))
                    Text(won(aSum - dSum), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("자산 ${won(aSum)}", "부채 ${won(dSum)}").forEach {
                            Text(
                                it, color = Color.White, style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.2f))
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            item {
                OutlinedButton(onClick = { bulk = true }, shape = RoundedCornerShape(14.dp)) { Text("잔액 한번에 갱신") }
            }

            item {
                AppCard {
                    Text("비상금 지표", fontWeight = FontWeight.Bold)
                    if (months == null) {
                        Text(
                            "끝난 기간의 지출 기록이 쌓이면 계산해 드려요",
                            style = MaterialTheme.typography.bodySmall, color = sub,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    } else {
                        val grade = when {
                            months < 1 -> "한 달도 버티기 어려워요"
                            months < 3 -> "조금 부족해요"
                            months < 6 -> "안정적이에요"
                            else -> "충분해요"
                        }
                        Text(
                            "%.1f개월".format(months),
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold
                        )
                        Text(grade, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        AppProgress(minOf(months, 6.0).times(100).toLong(), 600L, color = Color(0xFF22C55E))
                        Text(
                            "현금성 자산 ${won(liquid)} ÷ 월 평균 지출 ${won(avgExpense)}",
                            style = MaterialTheme.typography.bodySmall, color = sub,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }

            item {
                AppCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("자산", fontWeight = FontWeight.Bold)
                        Text(won(aSum), fontWeight = FontWeight.SemiBold)
                    }
                    if (assets.isEmpty()) {
                        Text("등록한 자산이 없어요", color = sub, modifier = Modifier.padding(vertical = 12.dp))
                    }
                    assets.forEachIndexed { i, a ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row2(a)
                    }
                }
            }

            item {
                AppCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("부채", fontWeight = FontWeight.Bold)
                        Text(won(dSum), fontWeight = FontWeight.SemiBold, color = Color(0xFFEA580C))
                    }
                    if (debts.isEmpty()) {
                        Text("등록한 부채가 없어요", color = sub, modifier = Modifier.padding(vertical = 12.dp))
                    }
                    debts.forEachIndexed { i, a ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row2(a)
                    }
                }
            }
        }
    }

    edit?.let { a ->
        var text by remember(a.id) { mutableStateOf(a.balance.toString()) }
        AlertDialog(
            onDismissRequest = { edit = null },
            title = { Text("${a.emoji} ${a.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (kindOf(a.kind).liability) "남은 금액(갚아야 할 금액)을 입력하세요" else "현재 잔액을 입력하세요",
                        style = MaterialTheme.typography.bodySmall, color = sub
                    )
                    AmountField(text, { text = it }, "잔액")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = text.toLongOrNull() ?: 0L
                    edit = null
                    scope.launch {
                        val ok = saveBalance(a.id, v)
                        msg = if (ok) null else "저장하지 못했어요. 인터넷 연결을 확인해 주세요"
                        load()
                    }
                }) { Text("저장") }
            },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("취소") } }
        )
    }

    if (bulk) {
        BulkSheet(
            list = list.orEmpty(),
            onDismiss = { bulk = false },
            onSaved = { bulk = false; load() }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BulkSheet(list: List<AccDown>, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val vals = remember { mutableStateMapOf<String, String>().apply { list.forEach { put(it.id, it.balance.toString()) } } }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val changed = list.filter { (vals[it.id]?.toLongOrNull() ?: 0L) != it.balance }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("잔액 한번에 갱신", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "바뀐 계정만 오늘 날짜로 기록돼요",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            list.forEach { a ->
                AmountField(vals[a.id] ?: "", { vals[a.id] = it }, "${a.emoji} ${a.name}")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            GradientButton(
                text = if (busy) "저장 중..." else if (changed.isEmpty()) "닫기" else "${changed.size}개 저장",
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (changed.isEmpty()) {
                        onDismiss()
                    } else {
                        busy = true
                        scope.launch {
                            var ok = true
                            for (a in changed) {
                                if (!saveBalance(a.id, vals[a.id]?.toLongOrNull() ?: 0L)) ok = false
                            }
                            busy = false
                            if (ok) onSaved() else error = "일부를 저장하지 못했어요. 인터넷 연결을 확인해 주세요"
                        }
                    }
                }
            )
        }
    }
}