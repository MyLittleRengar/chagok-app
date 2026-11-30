package com.project.autoledger

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SettingsUp(@SerialName("month_start_day") val monthStartDay: Int)

private suspend fun saveSetup(ctx: Context, day: Int, budget: Long) {
    Period.set(ctx, day)
    runCatching {
        Supa.client.from("user_settings").upsert(SettingsUp(day)) { onConflict = "user_id" }
    }
    if (budget > 0) {
        val ok = runCatching {
            Supa.client.from("budgets").upsert(BudgetUp("total", budget)) { onConflict = "user_id,key" }
        }.isSuccess
        if (ok) AppDb.get(ctx).budgetDao().insertAll(listOf(BudgetEntity("total", budget)))
    }
    runCatching { WidgetUpdater.refresh(ctx) }
}

@Composable
private fun StatusAction(ok: Boolean, okText: String, badText: String, action: String, onAction: () -> Unit) {
    val green = Color(0xFF16A34A)
    AppCard {
        if (ok) {
            Text(okText, color = green, fontWeight = FontWeight.Bold)
        } else {
            Text(badText, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            GradientButton(text = action, onClick = onAction, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as ComponentActivity
    val scope = rememberCoroutineScope()
    val total = 6
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    var step by rememberSaveable { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    var day by rememberSaveable { mutableIntStateOf(Period.day) }
    var budget by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    DisposableEffect(activity) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        activity.lifecycle.addObserver(obs)
        onDispose { activity.lifecycle.removeObserver(obs) }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    val access = remember(tick) { Health.accessOn(ctx) }
    val battery = remember(tick) { Health.batteryOk(ctx) }
    val notif = remember(tick) { Health.notifOk(ctx) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(total) { i ->
                    Box(
                        Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(50)).background(
                            if (i <= step) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                }
            }

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (step) {
                    0 -> {
                        Spacer(Modifier.height(24.dp))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { AppLogo(84.dp) }
                        Text(
                            "차곡에 오신 걸 환영해요", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "카드·은행 앱의 결제 알림을 자동으로 읽어 가계부에 기록해요. 몇 가지만 설정하면 바로 쓸 수 있어요.",
                            color = sub, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                        )
                        AppCard {
                            Text("🔒 알림 원문은 저장하지 않고, 금액·가맹점 같은 결과만 기록해요.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    1 -> {
                        Text("🔔", fontSize = 40.sp)
                        Text("알림 접근 허용", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "결제 알림을 읽으려면 꼭 필요한 설정이에요. 목록에서 '차곡'을 켜 주세요.",
                            color = sub
                        )
                        StatusAction(
                            ok = access, okText = "켜져 있어요 ✓",
                            badText = "꺼져 있어서 결제가 자동으로 기록되지 않아요",
                            action = "알림 접근 설정 열기",
                            onAction = { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                        )
                    }
                    2 -> {
                        Text("🔋", fontSize = 40.sp)
                        Text("배터리 절전 해제", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "절전 기능이 앱을 재우면 알림을 놓칠 수 있어요. 앱 정보 → 배터리에서 '제한 없음'으로 바꿔 주세요.",
                            color = sub
                        )
                        StatusAction(
                            ok = battery, okText = "제한 없음 ✓",
                            badText = "절전으로 수집이 멈출 수 있어요",
                            action = "앱 정보 열기",
                            onAction = {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                                )
                            }
                        )
                    }
                    3 -> {
                        Text("📣", fontSize = 40.sp)
                        Text("알림 권한", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "예산 초과, 이상 지출, 수집이 꺼졌을 때 알려드리려면 알림을 보낼 수 있어야 해요.",
                            color = sub
                        )
                        StatusAction(
                            ok = notif, okText = "허용됨 ✓",
                            badText = "허용하지 않으면 알림을 받을 수 없어요",
                            action = "알림 허용하기",
                            onAction = {
                                if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        )
                    }
                    4 -> {
                        Text("📅", fontSize = 40.sp)
                        Text("내 한 달 정하기", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Text("월급일처럼 한 달의 시작으로 삼을 날짜를 골라요. 나중에 웹이나 설정에서 바꿀 수 있어요.", color = sub)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (1..28).forEach { d ->
                                FilterChip(selected = day == d, onClick = { day = d }, label = { Text("${d}일") })
                            }
                        }
                        Text(
                            if (day == 1) "1일이면 일반 달력 기준이에요" else "${day}일부터 다음 달 ${day - 1}일까지가 한 달이에요",
                            style = MaterialTheme.typography.bodySmall, color = sub
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("한 달 예산 (선택)", fontWeight = FontWeight.Bold)
                        AmountField(budget, { budget = it }, "월 전체 예산")
                    }
                    else -> {
                        Spacer(Modifier.height(16.dp))
                        Text("🎉", fontSize = 56.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                        Text(
                            "준비 끝!", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                        )
                        AppCard {
                            listOf(
                                "알림 접근" to access,
                                "배터리 절전 해제" to battery,
                                "알림 권한" to notif
                            ).forEachIndexed { i, (label, ok) ->
                                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(label)
                                    Text(
                                        if (ok) "완료 ✓" else "나중에",
                                        color = if (ok) Color(0xFF16A34A) else sub, fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                        Text(
                            "완료하지 못한 항목은 설정 → 수집 상태에서 언제든 다시 할 수 있어요.",
                            color = sub, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) {
                    OutlinedButton(
                        onClick = { step-- }, enabled = !saving,
                        modifier = Modifier.height(52.dp), shape = RoundedCornerShape(16.dp)
                    ) { Text("이전") }
                }
                GradientButton(
                    text = if (step == total - 1) (if (saving) "저장 중..." else "시작하기") else "다음",
                    enabled = !saving,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (step < total - 1) {
                            step++
                        } else {
                            saving = true
                            scope.launch {
                                withContext(Dispatchers.IO) { saveSetup(ctx, day, budget.toLongOrNull() ?: 0L) }
                                saving = false
                                onFinish()
                            }
                        }
                    }
                )
            }
            if (step < total - 1) {
                TextButton(onClick = onFinish, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("나중에 설정할게요", color = sub)
                }
            }
        }
    }
}