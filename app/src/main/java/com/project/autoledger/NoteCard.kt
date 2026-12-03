package com.project.autoledger

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class NoteDown(val period: String = "", val body: String)

@Serializable
data class NoteUp(val period: String, val body: String)

fun periodKey(ym: YM): String = "%04d-%02d".format(ym.y, ym.m + 1)

@Composable
fun NoteCard(ym: YM) {
    val scope = rememberCoroutineScope()
    val key = periodKey(ym)
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    var saved by remember(key) { mutableStateOf<String?>(null) }   // null: 불러오는 중
    var text by remember(key) { mutableStateOf("") }
    var state by remember(key) { mutableStateOf("") }              // saving, saved, error, offline
    var showPast by remember { mutableStateOf(false) }
    var past by remember { mutableStateOf<List<NoteDown>?>(null) }

    LaunchedEffect(key) {
        val r = withContext(Dispatchers.IO) {
            runCatching {
                Supa.client.from("period_notes").select(Columns.list("period", "body")) {
                    filter { eq("period", key) }
                }.decodeList<NoteDown>()
            }
        }
        r.onSuccess { val b = it.firstOrNull()?.body ?: ""; saved = b; text = b }
        r.onFailure { saved = ""; state = "offline" }
    }

    LaunchedEffect(showPast, key) {
        if (showPast && past == null) {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    Supa.client.from("period_notes").select(Columns.list("period", "body")) {
                        filter { neq("period", key) }
                        order("period", Order.DESCENDING)
                        range(0L..11L)
                    }.decodeList<NoteDown>()
                }
            }
            past = r.getOrDefault(emptyList())
        }
    }

    val dirty = saved != null && text.trim() != saved

    AppCard {
        Text("${ym.m + 1}월 회고", fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(500); state = "" },
            enabled = saved != null,
            placeholder = { Text("이번 달은 어땠나요? 잘한 점이나 다음 달 다짐을 적어 보세요") },
            minLines = 3, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                when (state) {
                    "saved" -> "저장했어요"
                    "error" -> "저장하지 못했어요"
                    "offline" -> "인터넷이 연결되면 불러올 수 있어요"
                    else -> "${text.length}/500"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (state == "error" || state == "offline") MaterialTheme.colorScheme.error else sub
            )
            Button(
                enabled = dirty && state != "saving",
                shape = RoundedCornerShape(50),
                onClick = {
                    val body = text.trim()
                    state = "saving"
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                if (body.isEmpty()) {
                                    Supa.client.from("period_notes").delete { filter { eq("period", key) } }
                                } else {
                                    Supa.client.from("period_notes").upsert(NoteUp(key, body)) {
                                        onConflict = "user_id,period"
                                    }
                                }
                            }.isSuccess
                        }
                        if (ok) { text = body; saved = body; past = null; state = "saved" } else state = "error"
                    }
                }
            ) { Text(if (state == "saving") "저장 중..." else "저장") }
        }
        TextButton(onClick = { showPast = !showPast }) { Text(if (showPast) "지난 회고 닫기" else "지난 회고 보기") }
        if (showPast) {
            val list = past
            when {
                list == null -> Text("불러오는 중...", color = sub, style = MaterialTheme.typography.bodySmall)
                list.isEmpty() -> Text("아직 남긴 회고가 없어요", color = sub, style = MaterialTheme.typography.bodySmall)
                else -> list.forEach { n ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(
                            "${n.period.take(4)}년 ${n.period.drop(5).toIntOrNull() ?: 0}월",
                            style = MaterialTheme.typography.labelMedium, color = sub
                        )
                        Text(n.body, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}