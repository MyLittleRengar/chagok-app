package com.project.autoledger.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable

private const val PATH_SUMMARY = "/chagok/summary"
private const val PATH_RECORD = "/chagok/record"
private const val PATH_REFRESH = "/chagok/refresh"
private const val PATH_ACK = "/chagok/ack"

data class WFav(val id: String, val merchant: String, val amount: Long)

data class WState(
    val month: String,
    val spent: Long,
    val budget: Long,
    val today: Long,
    val perDay: Long,
    val hidden: Boolean,
    val favs: List<WFav>
)

private fun won(n: Long) = "%,d원".format(n)

private fun parse(m: DataMap): WState {
    val ids = m.getStringArray("favIds") ?: emptyArray()
    val names = m.getStringArray("favNames") ?: emptyArray()
    val amts = m.getLongArray("favAmts") ?: LongArray(0)
    return WState(
        month = m.getString("month", ""),
        spent = m.getLong("spent"),
        budget = m.getLong("budget"),
        today = m.getLong("today"),
        perDay = m.getLong("perDay", -1L),
        hidden = m.getBoolean("hidden"),
        favs = ids.indices.map { WFav(ids[it], names.getOrElse(it) { "" }, amts.getOrElse(it) { 0L }) }
    )
}

class MainActivity : ComponentActivity(), DataClient.OnDataChangedListener, MessageClient.OnMessageReceivedListener {
    private var state by mutableStateOf<WState?>(null)
    private var status by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WearApp(
                state = state,
                status = status,
                onRecord = { record(it) },
                onRefresh = { requestRefresh() }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        Wearable.getDataClient(this).addListener(this)
        Wearable.getMessageClient(this).addListener(this)
        loadCurrent()
        requestRefresh()
    }

    override fun onPause() {
        Wearable.getDataClient(this).removeListener(this)
        Wearable.getMessageClient(this).removeListener(this)
        super.onPause()
    }

    /** 이미 시계에 저장돼 있는 마지막 요약을 불러옴 */
    private fun loadCurrent() {
        Wearable.getDataClient(this).dataItems.addOnSuccessListener { buf ->
            try {
                for (item in buf) {
                    if (item.uri.path == PATH_SUMMARY) state = parse(DataMapItem.fromDataItem(item).dataMap)
                }
            } finally {
                buf.release()
            }
        }
    }

    override fun onDataChanged(events: DataEventBuffer) {
        for (e in events) {
            if (e.type == DataEvent.TYPE_CHANGED && e.dataItem.uri.path == PATH_SUMMARY) {
                state = parse(DataMapItem.fromDataItem(e.dataItem).dataMap)
            }
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == PATH_ACK) status = String(event.data, Charsets.UTF_8)
    }

    private fun send(path: String, payload: ByteArray, onNone: () -> Unit) {
        Wearable.getNodeClient(this).connectedNodes
            .addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) {
                    onNone()
                } else {
                    nodes.forEach { Wearable.getMessageClient(this).sendMessage(it.id, path, payload) }
                }
            }
            .addOnFailureListener { onNone() }
    }

    private fun record(f: WFav) {
        status = "기록 요청 중..."
        send(PATH_RECORD, f.id.toByteArray(Charsets.UTF_8)) { status = "폰과 연결되어 있지 않아요" }
    }

    private fun requestRefresh() {
        send(PATH_REFRESH, ByteArray(0)) { }
    }
}

@Composable
private fun BudgetBar(spent: Long, budget: Long) {
    val ratio = (spent.toFloat() / budget).coerceIn(0f, 1f)
    val color = when {
        spent > budget -> Color(0xFFEF4444)
        spent * 10 >= budget * 8 -> Color(0xFFF59E0B)
        else -> MaterialTheme.colors.primary
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth(0.8f)) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).clip(RoundedCornerShape(50)).background(color))
        }
        Text("예산 ${spent * 100 / budget}%", style = MaterialTheme.typography.caption2)
    }
}

@Composable
private fun WearApp(
    state: WState?,
    status: String?,
    onRecord: (WFav) -> Unit,
    onRefresh: () -> Unit
) {
    MaterialTheme {
        val listState = rememberScalingLazyListState()
        Scaffold(
            timeText = { TimeText() },
            vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
            positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
        ) {
            ScalingLazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (state == null) {
                    item {
                        Text(
                            "폰의 차곡 앱을 열어 주세요",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.body1
                        )
                    }
                    item {
                        Text(
                            "폰 앱과 같은 서명으로 설치해야 연결돼요",
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colors.onSurfaceVariant,
                            style = MaterialTheme.typography.caption2
                        )
                    }
                } else {
                    item {
                        Text(
                            "${state.month} 지출",
                            color = MaterialTheme.colors.onSurfaceVariant,
                            style = MaterialTheme.typography.caption1
                        )
                    }
                    item {
                        Text(
                            if (state.hidden) "금액 숨김" else won(state.spent),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.title1
                        )
                    }
                    if (!state.hidden && state.budget > 0) {
                        item { BudgetBar(state.spent, state.budget) }
                    }
                    if (!state.hidden && state.perDay >= 0) {
                        item {
                            val left = state.perDay - state.today
                            Text(
                                "오늘 ${won(state.today)} · " +
                                        if (left >= 0) "${won(left)} 남음" else "${won(-left)} 초과",
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.caption1
                            )
                        }
                    }
                    if (state.favs.isNotEmpty()) {
                        item {
                            Text(
                                "⭐ 바로 기록",
                                color = MaterialTheme.colors.onSurfaceVariant,
                                style = MaterialTheme.typography.caption1,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        items(state.favs) { f ->
                            if (state.hidden || f.amount == 0L) {
                                Chip(
                                    onClick = { onRecord(f) },
                                    label = { Text(f.merchant, maxLines = 1) },
                                    colors = ChipDefaults.secondaryChipColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Chip(
                                    onClick = { onRecord(f) },
                                    label = { Text(f.merchant, maxLines = 1) },
                                    secondaryLabel = { Text(won(f.amount)) },
                                    colors = ChipDefaults.secondaryChipColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
                status?.let {
                    item {
                        Text(
                            it,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.caption1,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
                item {
                    Chip(
                        onClick = onRefresh,
                        label = { Text("새로고침") },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
            }
        }
    }
}