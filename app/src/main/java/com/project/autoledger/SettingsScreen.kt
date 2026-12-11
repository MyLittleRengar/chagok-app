package com.project.autoledger

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val OkGreen = Color(0xFF16A34A)

@Composable
private fun StatusRow(
    title: String,
    ok: Boolean,
    okText: String,
    badText: String,
    action: String,
    onAction: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                if (ok) okText else badText,
                style = MaterialTheme.typography.bodySmall,
                color = if (ok) OkGreen else MaterialTheme.colorScheme.error
            )
        }
        if (!ok) {
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onAction, shape = RoundedCornerShape(12.dp)) { Text(action) }
        }
    }
}

@Composable
fun SettingsScreen(
    resumeTick: Int,
    unsynced: Int,
    unreadInbox: Int,
    onOpenInbox: () -> Unit,
    onOpenCapture: () -> Unit,
    onShowOnboarding: () -> Unit
) {
    val ctx = LocalContext.current
    val activity = ctx as FragmentActivity
    val scope = rememberCoroutineScope()
    val running by SyncEngine.running.collectAsState()
    val syncError by SyncEngine.error.collectAsState()
    val lastSync = remember(running, resumeTick) { SyncPrefs(ctx).lastSyncAt }
    val email = Supa.client.auth.currentUserOrNull()?.email ?: ""
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    // 수집 상태
    var permTick by remember { mutableIntStateOf(0) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permTick++
    }
    val listenerOn = remember(resumeTick) { Health.accessOn(ctx) }
    val batteryOk = remember(resumeTick) { Health.batteryOk(ctx) }
    val notifOk = remember(resumeTick, permTick) { Health.notifOk(ctx) }

    // 앱 잠금
    var lockOn by remember { mutableStateOf(AppLock.enabled(ctx)) }
    var timeout by remember { mutableLongStateOf(AppLock.timeoutMs(ctx)) }
    var lockMsg by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("설정", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)

        AppCard {
            Text("계정", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(email, color = sub)
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { scope.launch { Supa.client.auth.signOut() } },
                shape = RoundedCornerShape(14.dp)
            ) { Text("로그아웃") }
            Text(
                "로그아웃해도 이 폰에 저장된 내역은 남아 있어요. 다른 계정으로 로그인하면 자동으로 지워져요.",
                style = MaterialTheme.typography.bodySmall, color = sub,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        AppCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("알림함", fontWeight = FontWeight.Bold)
                    Text(
                        if (unreadInbox > 0) "읽지 않은 알림 ${unreadInbox}건" else "앱이 보낸 알림을 다시 볼 수 있어요",
                        style = MaterialTheme.typography.bodySmall, color = sub
                    )
                }
                OutlinedButton(onClick = onOpenInbox, shape = RoundedCornerShape(14.dp)) { Text("열기") }
            }
        }
        ThemeCard()
        HomeCardsCard()

        AppCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("앱 잠금", fontWeight = FontWeight.Bold)
                    Text(
                        "지문·얼굴·PIN·패턴으로 앱을 열어요",
                        style = MaterialTheme.typography.bodySmall, color = sub
                    )
                }
                Switch(
                    checked = lockOn,
                    onCheckedChange = { want ->
                        if (!AppLock.available(ctx)) {
                            lockMsg = "기기에 화면 잠금(PIN·패턴·지문)을 먼저 설정해 주세요"
                        } else {
                            AppLock.authenticate(
                                activity, if (want) "잠금 켜기 확인" else "잠금 끄기 확인"
                            ) { ok ->
                                if (ok) {
                                    AppLock.setEnabled(ctx, want)
                                    AppLock.applySecure(activity)
                                    lockOn = want
                                    scope.launch(Dispatchers.IO) { WidgetUpdater.refresh(ctx) }
                                    lockMsg = null
                                }
                            }
                        }
                    }
                )
            }
            if (lockOn) {
                Spacer(Modifier.height(12.dp))
                Text("앱을 벗어난 뒤 다시 잠그는 시점", style = MaterialTheme.typography.labelLarge, color = sub)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0L to "즉시", 60_000L to "1분 후", 300_000L to "5분 후").forEach { (ms, label) ->
                        FilterChip(
                            selected = timeout == ms,
                            onClick = { timeout = ms; AppLock.setTimeoutMs(ctx, ms) },
                            label = { Text(label) }
                        )
                    }
                }
                Text(
                    "잠금을 켜면 최근 앱 화면에서 내용이 가려지고 스크린샷이 막혀요.",
                    style = MaterialTheme.typography.bodySmall, color = sub,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            lockMsg?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp))
            }
        }

        AppCard {
            Text("동기화", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "마지막 동기화: " + if (lastSync == 0L) "아직 없음"
                else SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA).format(Date(lastSync)),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                if (unsynced == 0) "서버에 올릴 내역이 없어요" else "서버에 올리지 못한 내역 ${unsynced}건",
                style = MaterialTheme.typography.bodyMedium,
                color = if (unsynced == 0) OkGreen else sub
            )
            syncError?.let {
                Text("실패: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            GradientButton(
                text = if (running) "동기화 중..." else "지금 동기화",
                enabled = !running,
                modifier = Modifier.fillMaxWidth(),
                onClick = { scope.launch(Dispatchers.IO) { SyncEngine.run(ctx) } }
            )
            Text(
                "웹에서 바꾼 내용은 앱을 열 때 자동으로 가져와요.",
                style = MaterialTheme.typography.bodySmall, color = sub,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        BackupCard()

        AppCard {
            Text("수집 상태", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            StatusRow(
                title = "알림 접근",
                ok = listenerOn,
                okText = "켜짐 ✓",
                badText = "꺼져 있어서 결제가 기록되지 않아요",
                action = "켜기",
                onAction = {
                    ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            )
            StatusRow(
                title = "배터리 절전",
                ok = batteryOk,
                okText = "제한 없음 ✓",
                badText = "절전으로 수집이 멈출 수 있어요 (앱 정보 → 배터리 → 제한 없음)",
                action = "설정",
                onAction = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    )
                }
            )
            StatusRow(
                title = "경고 알림 권한",
                ok = notifOk,
                okText = "허용됨 ✓",
                badText = "수집이 꺼졌을 때 알려드릴 수 없어요",
                action = "허용",
                onAction = {
                    if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onOpenCapture, shape = RoundedCornerShape(14.dp)) { Text("수집 점검") }
        }

        AlertSettingsCard()
        QuickAccessCard()
        SmsCard(resumeTick)
        WearCard(resumeTick)
        A11yCard()

        AppCard {
            Text("테스트", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            val merchant = listOf("스타벅스", "GS25", "배달의민족", "티머니").random()
                            val amount = (10..300).random() * 100L
                            Ingest.process(
                                ctx, "test", "KB Pay",
                                "승인\n$merchant ${"%,d".format(amount)}원\n일시불"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                ) { Text("테스트 결제") }
                OutlinedButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            Ingest.process(
                                ctx, "test", "신한카드(1234) 승인",
                                "홍길동님 1234-5678-9012-3456\n잔액 1,234,567원"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                ) { Text("마스킹 테스트") }
            }
            Text(
                "테스트로 만든 내역은 내역 탭에서 눌러 삭제할 수 있어요.",
                style = MaterialTheme.typography.bodySmall, color = sub,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        AppCard {
            Text("시작 안내", fontWeight = FontWeight.Bold)
            Text(
                "알림 접근, 배터리, 월 시작일, 예산 설정을 처음부터 다시 안내해요",
                style = MaterialTheme.typography.bodySmall, color = sub,
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
            )
            OutlinedButton(onClick = onShowOnboarding, shape = RoundedCornerShape(14.dp)) {
                Text("시작 안내 다시 보기")
            }
        }
        Text(
            "차곡 1.0 · 차곡차곡 쌓이는 가계부",
            style = MaterialTheme.typography.bodySmall, color = sub,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}