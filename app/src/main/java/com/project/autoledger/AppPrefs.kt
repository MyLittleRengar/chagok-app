package com.project.autoledger

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 금액 가리기 */
object MaskPref {
    var on by mutableStateOf(false)
        private set

    private fun p(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("chagok_mask", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        on = p(ctx).getBoolean("on", false)
    }

    fun set(ctx: Context, v: Boolean) {
        p(ctx).edit().putBoolean("on", v).apply()
        on = v
        CoroutineScope(Dispatchers.IO).launch { runCatching { WidgetUpdater.refresh(ctx) } }
    }
}

/** 홈 화면 카드의 표시 여부와 순서 */
object HomePrefs {
    val LABELS = linkedMapOf(
        "today" to "오늘 쓸 수 있는 금액",
        "mini" to "요약 통계",
        "category" to "카테고리",
        "note" to "월간 회고",
        "recent" to "최근 내역"
    )
    private val IDS = LABELS.keys.toList()

    var order by mutableStateOf(IDS)
        private set
    var hidden by mutableStateOf(emptySet<String>())
        private set

    private fun p(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("chagok_home", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        val o = p(ctx).getString("order", "")!!.split(",").filter { it in IDS }.distinct().toMutableList()
        for (id in IDS) if (id !in o) o.add(id)
        order = o
        hidden = p(ctx).getString("hidden", "")!!.split(",").filter { it in IDS }.toSet()
    }

    private fun save(ctx: Context) {
        p(ctx).edit()
            .putString("order", order.joinToString(","))
            .putString("hidden", hidden.joinToString(","))
            .apply()
    }

    fun move(ctx: Context, i: Int, d: Int) {
        val j = i + d
        if (i !in order.indices || j !in order.indices) return
        val o = order.toMutableList()
        val t = o[i]; o[i] = o[j]; o[j] = t
        order = o
        save(ctx)
    }

    fun toggle(ctx: Context, id: String) {
        hidden = if (id in hidden) hidden - id else hidden + id
        save(ctx)
    }

    fun reset(ctx: Context) {
        order = IDS
        hidden = emptySet()
        save(ctx)
    }
}

/** 첫 실행 안내를 봤는지 */
object Onboarding {
    private fun p(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("chagok_onboarding", Context.MODE_PRIVATE)

    fun done(ctx: Context) = p(ctx).getBoolean("done", false)
    fun setDone(ctx: Context) = p(ctx).edit().putBoolean("done", true).apply()
}

@Composable
fun HomeCardsCard() {
    val ctx = LocalContext.current
    val order = HomePrefs.order
    val hidden = HomePrefs.hidden
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    AppCard {
        Text("홈 화면 카드", fontWeight = FontWeight.Bold)
        Text(
            "홈에 보일 카드와 순서를 정해요",
            style = MaterialTheme.typography.bodySmall, color = sub,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
        )
        order.forEachIndexed { i, id ->
            val off = id in hidden
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    HomePrefs.LABELS[id] ?: id, Modifier.weight(1f),
                    color = if (off) sub else MaterialTheme.colorScheme.onSurface
                )
                TextButton(onClick = { HomePrefs.move(ctx, i, -1) }, enabled = i > 0) { Text("▲") }
                TextButton(onClick = { HomePrefs.move(ctx, i, 1) }, enabled = i < order.lastIndex) { Text("▼") }
                TextButton(onClick = { HomePrefs.toggle(ctx, id) }) { Text(if (off) "표시" else "숨기기") }
            }
        }
        TextButton(onClick = { HomePrefs.reset(ctx) }) { Text("기본값으로 되돌리기") }
    }
}