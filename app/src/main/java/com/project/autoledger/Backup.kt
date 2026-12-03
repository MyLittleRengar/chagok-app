package com.project.autoledger

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Backup {
    // 웹의 백업 파일과 같은 형식 (웹 설정에서 이 파일로 복원할 수 있음)
    private val TABLES = listOf(
        "categories" to "id", "accounts" to "id", "transactions" to "id",
        "category_rules" to "id", "budgets" to "id", "budget_overrides" to "id",
        "favorites" to "id", "recurring" to "id", "goals" to "id",
        "installments" to "id", "merchant_aliases" to "id", "annual_budgets" to "id",
        "period_notes" to "id", "user_settings" to "user_id", "account_snapshots" to "id"
    )

    suspend fun build(): String = withContext(Dispatchers.IO) {
        val tables = buildJsonObject {
            for ((name, orderCol) in TABLES) {
                val rows = mutableListOf<JsonElement>()
                var from = 0L
                while (true) {
                    val res = Supa.client.from(name).select {
                        order(orderCol, Order.ASCENDING)
                        range(from..(from + 999))
                    }
                    val arr = Json.parseToJsonElement(res.data).jsonArray
                    rows.addAll(arr)
                    if (arr.size < 1000) break
                    from += 1000
                }
                put(name, JsonArray(rows))
            }
        }
        buildJsonObject {
            put("app", "chagok")
            put("version", 1)
            put("exportedAt", java.time.Instant.now().toString())
            put("tables", tables)
        }.toString()
    }
}

@Composable
fun BackupCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        msg = "백업을 만드는 중..."
        scope.launch {
            val r = runCatching {
                val text = Backup.build()
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                        ?: throw IllegalStateException("파일을 열 수 없어요")
                }
                text.length
            }
            busy = false
            msg = r.fold(
                { "백업 파일을 저장했어요 (${it / 1024}KB)" },
                { "백업하지 못했어요. 인터넷 연결을 확인해 주세요 (${it.message})".take(160) }
            )
        }
    }

    AppCard {
        Text("백업", fontWeight = FontWeight.Bold)
        Text(
            "모든 데이터를 파일로 저장해요. 파일에는 금융 정보가 들어 있으니 안전한 곳에 보관하고, 복원은 웹 설정에서 같은 파일로 할 수 있어요.",
            style = MaterialTheme.typography.bodySmall, color = sub,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
        )
        OutlinedButton(
            enabled = !busy, shape = RoundedCornerShape(14.dp),
            onClick = {
                val name = "차곡_백업_" + SimpleDateFormat("yyyyMMdd", Locale.KOREA).format(Date()) + ".json"
                launcher.launch(name)
            }
        ) { Text(if (busy) "저장 중..." else "백업 파일 저장") }
        msg?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = sub, modifier = Modifier.padding(top = 8.dp))
        }
    }
}