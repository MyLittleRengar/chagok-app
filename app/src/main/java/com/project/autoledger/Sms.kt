package com.project.autoledger

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.provider.Telephony
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object SmsPref {
    private fun p(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("chagok_sms", Context.MODE_PRIVATE)

    fun on(ctx: Context) = p(ctx).getBoolean("on", false)
    fun set(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("on", v).apply()

    fun granted(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
}

/** 문자가 도착하면 결제 문자만 골라 기존 수집 경로(Ingest)로 넘김 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!SmsPref.on(ctx)) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (msgs.isNullOrEmpty()) return

        val sender = (msgs[0].originatingAddress ?: "").filter { it.isDigit() || it == '+' }.ifEmpty { "unknown" }
        val body = msgs.joinToString("") { it.messageBody ?: "" }
        if (!Ingest.looksLikePayment(null, body)) return
        if (SKIP.any { body.contains(it) }) return

        val app = ctx.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Ingest.process(app, "sms:$sender", null, body)
            } catch (e: Exception) {
                // 실패해도 다음 문자에 영향이 없도록 무시
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val SKIP = listOf("인증번호", "[광고]", "(광고)", "무료수신거부", "수신거부")
    }
}

@Composable
fun SmsCard(resumeTick: Int) {
    val ctx = LocalContext.current
    val sub = MaterialTheme.colorScheme.onSurfaceVariant
    var granted by remember(resumeTick) { mutableStateOf(SmsPref.granted(ctx)) }
    var on by remember(resumeTick) { mutableStateOf(SmsPref.on(ctx)) }
    var note by remember { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) {
            SmsPref.set(ctx, true)
            on = true
            note = null
        } else {
            note = "권한이 허용되지 않았어요"
        }
    }

    AppCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("문자 수집", fontWeight = FontWeight.Bold)
                Text(
                    "앱 알림이 오지 않는 카드 승인 문자를 읽어 기록해요",
                    style = MaterialTheme.typography.bodySmall, color = sub
                )
            }
            Switch(
                checked = on && granted,
                onCheckedChange = { want ->
                    if (!want) {
                        SmsPref.set(ctx, false)
                        on = false
                    } else if (granted) {
                        SmsPref.set(ctx, true)
                        on = true
                    } else {
                        launcher.launch(Manifest.permission.RECEIVE_SMS)
                    }
                }
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "문자 원문은 저장하지 않아요. 결제로 보이는 문자의 금액·가맹점만 읽고, 가려진 문구는 수집 점검에 7일 동안만 남아요. 인증번호와 광고 문자는 읽지 않아요.",
            style = MaterialTheme.typography.bodySmall, color = sub
        )
        if (!granted) {
            Text(
                "권한 창이 뜨지 않으면 앱 정보 → 오른쪽 위 ⋮ → '제한된 설정 허용'을 먼저 켜 주세요.",
                style = MaterialTheme.typography.bodySmall, color = sub,
                modifier = Modifier.padding(top = 6.dp)
            )
            OutlinedButton(
                onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    )
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) { Text("앱 정보 열기") }
        }
        note?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                val app = ctx.applicationContext
                CoroutineScope(Dispatchers.IO).launch {
                    Ingest.process(app, "sms:test", null, "[Web발신]\n테스트카드 승인\n12,000원 일시불\n테스트가게")
                }
            },
            shape = RoundedCornerShape(14.dp)
        ) { Text("테스트 문자 처리") }
    }
}