package com.project.autoledger

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch

@Composable
fun MfaScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().systemBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 380.dp).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AppLogo(64.dp)
                Text("2단계 인증", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    "인증 앱에 표시된 6자리 코드를 입력해 주세요",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) },
                    label = { Text("인증 코드") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
                )
                GradientButton(
                    text = if (busy) "확인 중..." else "확인",
                    enabled = !busy && code.length == 6,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val factor = Supa.client.auth.mfa.verifiedFactors.firstOrNull()
                                    ?: throw IllegalStateException("연결된 인증 앱이 없어요")
                                Supa.client.auth.mfa.createChallengeAndVerify(factor.id, code)
                                code = ""
                                msg = null
                                SyncWorker.enqueue(ctx)
                            } catch (e: Exception) {
                                code = ""
                                msg = "코드가 맞지 않아요. 인증 앱에 표시된 최신 6자리를 입력해 주세요"
                            }
                            busy = false
                        }
                    }
                )
                msg?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { scope.launch { Supa.client.auth.signOut() } }) { Text("로그아웃") }
            }
        }
    }
}