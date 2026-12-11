package com.project.autoledger

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() }
}

/** 시계로 요약을 보냄. 금액이 가려져야 하는 상태면 금액은 보내지 않음 */
object WearSync {
    const val PATH_SUMMARY = "/chagok/summary"
    const val PATH_RECORD = "/chagok/record"
    const val PATH_REFRESH = "/chagok/refresh"
    const val PATH_ACK = "/chagok/ack"

    private var lastHash = 0

    suspend fun push(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        val db = AppDb.get(app)
        val ym = YM.now()
        val now = System.currentTimeMillis()
        val txs = db.txDao().between(ym.start(), ym.end()).filter { it.type != "transfer" }
        val expense = txs.filter { it.type == "expense" }.sumOf { it.amount }
        val total = db.budgetDao().list().firstOrNull { it.key == "total" }?.amount ?: 0L
        val todayStart = startOfDay(now)
        val today = txs.filter { it.type == "expense" && it.occurredAt >= todayStart }.sumOf { it.amount }
        val leftDays = (ym.daysIn() - dayIdx(now, ym.start())).coerceAtLeast(1)
        val perDay = if (total > 0) (total - (expense - today)) / leftDays else -1L
        val hidden = AppLock.enabled(app) || MaskPref.on
        val favs = db.favDao().list().take(6)

        val month = "${ym.m + 1}월"
        val ids = favs.map { it.id }.toTypedArray()
        val names = favs.map { it.merchant }.toTypedArray()
        val amts = favs.map { if (hidden) 0L else it.amount }.toLongArray()
        val spent = if (hidden) 0L else expense
        val budget = if (hidden) 0L else total
        val todayV = if (hidden) 0L else today
        val perDayV = if (hidden) -1L else perDay

        val hash = listOf(month, spent, budget, todayV, perDayV, hidden, ids.toList(), names.toList(), amts.toList()).hashCode()
        if (!force && hash == lastHash) return

        val req = PutDataMapRequest.create(PATH_SUMMARY).apply {
            dataMap.putString("month", month)
            dataMap.putLong("spent", spent)
            dataMap.putLong("budget", budget)
            dataMap.putLong("today", todayV)
            dataMap.putLong("perDay", perDayV)
            dataMap.putBoolean("hidden", hidden)
            dataMap.putStringArray("favIds", ids)
            dataMap.putStringArray("favNames", names)
            dataMap.putLongArray("favAmts", amts)
            dataMap.putLong("at", now)
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(app).putDataItem(req).await()
        lastHash = hash
    }
}

/** 시계에서 온 요청(기록, 새로고침)을 처리 */
class WearListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        val app = applicationContext
        when (event.path) {
            WearSync.PATH_RECORD -> {
                val favId = String(event.data, Charsets.UTF_8)
                val reply = runBlocking(Dispatchers.IO) {
                    val f = AppDb.get(app).favDao().get(favId)
                    if (f == null) "즐겨찾기를 찾지 못했어요" else try {
                        TxActions.save(
                            app, null,
                            TxForm(f.type, f.amount, f.merchant, f.categoryId, System.currentTimeMillis(), "")
                        )
                        "${f.merchant} ${won(f.amount)} 기록했어요"
                    } catch (e: Exception) {
                        "기록하지 못했어요"
                    }
                }
                Wearable.getMessageClient(app).sendMessage(event.sourceNodeId, WearSync.PATH_ACK, reply.toByteArray(Charsets.UTF_8))
            }
            WearSync.PATH_REFRESH -> runBlocking(Dispatchers.IO) { runCatching { WearSync.push(app, force = true) } }
        }
    }
}

@Composable
fun WearCard(resumeTick: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sub = MaterialTheme.colorScheme.onSurfaceVariant
    var info by remember(resumeTick) { mutableStateOf("확인 중...") }

    LaunchedEffect(resumeTick) {
        info = runCatching {
            val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
            if (nodes.isEmpty()) "연결된 시계가 없어요" else "연결된 시계: " + nodes.joinToString { it.displayName }
        }.getOrElse { "시계 연동을 사용할 수 없어요" }
    }

    AppCard {
        Text("시계 연동", fontWeight = FontWeight.Bold)
        Text(
            "Wear OS 시계에서 이번 달 지출을 보고 즐겨찾기를 눌러 바로 기록해요",
            style = MaterialTheme.typography.bodySmall, color = sub,
            modifier = Modifier.padding(top = 2.dp)
        )
        Text(info, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            shape = RoundedCornerShape(14.dp),
            onClick = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { runCatching { WearSync.push(ctx.applicationContext, force = true) }.isSuccess }
                    info = if (ok) "시계로 보냈어요" else "보내지 못했어요. 시계 연결을 확인해 주세요"
                }
            }
        ) { Text("지금 시계로 보내기") }
    }
}