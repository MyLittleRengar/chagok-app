package com.project.autoledger

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun appLabel(ctx: Context, pkg: String): String = try {
    val pm = ctx.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
} catch (e: Exception) {
    pkg   // 다른 앱의 이름을 읽을 수 없으면 패키지명을 그대로 표시
}

private fun statusInfo(s: String): Pair<String, Color> = when (s) {
    "saved" -> "저장됨" to Color(0xFF2E7D32)
    "saved_check" -> "가맹점 확인 필요" to Color(0xFFEF6C00)
    "duplicate" -> "중복" to Color(0xFF757575)
    "canceled" -> "취소(제외)" to Color(0xFF757575)
    else -> "해석 실패" to Color(0xFFC62828)
}

@Composable
fun CaptureScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDb.get(ctx) }
    val logs by db.captureDao().recent().collectAsState(initial = emptyList())
    val pending by db.candidateDao().pending().collectAsState(initial = emptyList())
    val added by db.candidateDao().added().collectAsState(initial = emptyList())
    val fmt = remember { SimpleDateFormat("MM/dd HH:mm", Locale.KOREA) }
    val listenerOn = remember {
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    }

    var tab by remember { mutableIntStateOf(0) }
    var onlyIssues by remember { mutableStateOf(false) }
    val visible = if (onlyIssues) logs.filter { it.status == "no_match" || it.status == "saved_check" } else logs

    fun copy(text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("capture", text))
        Toast.makeText(ctx, "복사했어요. 붙여 넣기 전에 가려졌는지 확인하세요", Toast.LENGTH_SHORT).show()
    }

    Column(modifier = Modifier.statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 뒤로") }
            Text("수집 점검", style = MaterialTheme.typography.titleLarge)
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text(
                if (listenerOn) "알림 접근: 켜짐 ✓" else "알림 접근: 꺼짐 ✗",
                color = if (listenerOn) Color(0xFF2E7D32) else Color(0xFFC62828)
            )
            if (!listenerOn) {
                TextButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }) { Text("설정 열기") }
            }
        }

        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }) {
                Text("수집 기록", Modifier.padding(12.dp))
            }
            Tab(selected = tab == 1, onClick = { tab = 1 }) {
                Text("후보 앱" + if (pending.isNotEmpty()) " (${pending.size})" else "", Modifier.padding(12.dp))
            }
        }

        if (tab == 0) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                FilterChip(selected = !onlyIssues, onClick = { onlyIssues = false }, label = { Text("전체") })
                FilterChip(selected = onlyIssues, onClick = { onlyIssues = true }, label = { Text("확인 필요만") })
                Spacer(Modifier.weight(1f))
                TextButton(onClick = {
                    scope.launch(Dispatchers.IO) { db.captureDao().deleteAll() }
                }) { Text("전체 삭제") }
            }
            Text(
                "카드번호·계좌번호·이름·잔액은 자동으로 가려서 저장돼요. 7일 뒤 자동 삭제되고 서버에는 올라가지 않아요.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))

            if (visible.isEmpty()) {
                Text("아직 수집된 알림이 없어요. 카드나 은행 앱의 결제·입출금 알림이 오면 여기에 나타나요.")
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(visible, key = { it.id }) { log ->
                    val label = appLabel(ctx, log.pkg)
                    val (statusText, statusColor) = statusInfo(log.status)
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label, style = MaterialTheme.typography.titleSmall)
                                Text(statusText, color = statusColor, style = MaterialTheme.typography.labelLarge)
                            }
                            Text(
                                "${fmt.format(Date(log.receivedAt))} · ${log.pkg}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (!log.title.isNullOrBlank()) {
                                Text(log.title, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (!log.text.isNullOrBlank()) {
                                Text(log.text, style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = {
                                copy(
                                    "앱: $label (${log.pkg})\n상태: $statusText\n" +
                                            "제목: ${log.title ?: ""}\n내용: ${log.text ?: ""}"
                                )
                            }) { Text("복사") }
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                "목록에 없는 앱에서 결제 알림처럼 보이는 알림이 오면 여기에 앱 이름만 나타나요. " +
                        "알림 내용은 저장하지 않아요. 카드·은행 앱이면 '추가'를 눌러 수집하세요.",
                style = MaterialTheme.typography.bodySmall
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                if (pending.isEmpty()) {
                    item { Text("새로 발견된 앱이 없어요.") }
                }
                items(pending, key = { it.pkg }) { c ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(appLabel(ctx, c.pkg), style = MaterialTheme.typography.titleSmall)
                            Text(c.pkg, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "결제 알림처럼 보인 횟수 ${c.hitCount}회 · 최근 ${fmt.format(Date(c.lastAt))}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        db.candidateDao().setState(c.pkg, CandidateState.ADDED)
                                    }
                                }) { Text("추가") }
                                OutlinedButton(onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        db.candidateDao().setState(c.pkg, CandidateState.IGNORED)
                                    }
                                }) { Text("무시") }
                            }
                        }
                    }
                }

                item {
                    Text(
                        "수집 중인 추가 앱",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
                if (added.isEmpty()) {
                    item { Text("아직 추가한 앱이 없어요.", style = MaterialTheme.typography.bodySmall) }
                }
                items(added, key = { "a-" + it.pkg }) { c ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(appLabel(ctx, c.pkg), style = MaterialTheme.typography.bodyLarge)
                            Text(c.pkg, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = {
                            scope.launch(Dispatchers.IO) { db.candidateDao().remove(c.pkg) }
                        }) { Text("해제") }
                    }
                }
            }
        }
    }
}