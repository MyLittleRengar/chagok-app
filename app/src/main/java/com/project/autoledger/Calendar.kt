package com.project.autoledger

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected

/** 기간 시작일부터 며칠째인지 (0부터) */
fun dayIdx(ms: Long, startMs: Long): Int =
    Math.round((startOfDay(ms) - startOfDay(startMs)) / 86_400_000.0).toInt()

private class DayTotals(val exp: LongArray, val inc: LongArray, val maxExp: Long)

@Composable
fun CalendarGrid(ym: YM, txs: List<TxEntity>, selected: Int, onSelect: (Int) -> Unit) {
    val days = ym.daysIn()
    val startMs = ym.start()

    val totals = remember(txs, ym, Period.day) {
        val exp = LongArray(days)
        val inc = LongArray(days)
        for (t in txs) {
            if (t.type == "transfer") continue
            val i = dayIdx(t.occurredAt, startMs)
            if (i !in 0 until days) continue
            if (t.type == "income") inc[i] += t.amount else exp[i] += t.amount
        }
        DayTotals(exp, inc, exp.maxOrNull() ?: 0L)
    }

    val first = Calendar.getInstance().apply { timeInMillis = startMs }
    val lead = first.get(Calendar.DAY_OF_WEEK) - 1
    val todayIdx = dayIdx(System.currentTimeMillis(), startMs)
    val rows = (lead + days + 6) / 7
    val primary = MaterialTheme.colorScheme.primary
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    AppCard {
        Row(Modifier.fillMaxWidth()) {
            listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { i, w ->
                Text(
                    w, Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = when (i) {
                        0 -> Color(0xFFF87171)
                        6 -> Color(0xFF60A5FA)
                        else -> sub
                    }
                )
            }
        }
        Spacer(Modifier.height(6.dp))

        for (r in 0 until rows) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (c in 0 until 7) {
                    val idx = r * 7 + c - lead
                    if (idx !in 0 until days) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val exp = totals.exp[idx]
                        val inc = totals.inc[idx]
                        val ratio = if (totals.maxExp > 0) exp.toFloat() / totals.maxExp else 0f
                        val dayNum = Calendar.getInstance().apply {
                            timeInMillis = startMs
                            add(Calendar.DAY_OF_YEAR, idx)
                        }.get(Calendar.DAY_OF_MONTH)
                        val today = idx == todayIdx
                        val shape = RoundedCornerShape(10.dp)
                        val desc = "${dayNum}일" +
                                (if (exp > 0) ", 지출 ${spokenWon(exp)}" else ", 지출 없음") +
                                (if (inc > 0) ", 수입 ${spokenWon(inc)}" else "")

                        Column(
                            Modifier.weight(1f).aspectRatio(0.8f).clip(shape)
                                .background(if (exp > 0) primary.copy(alpha = 0.08f + 0.3f * ratio) else Color.Transparent)
                                .then(if (selected == idx) Modifier.border(2.dp, primary, shape) else Modifier)
                                .clickable { onSelect(idx) }
                                .clearAndSetSemantics {
                                    contentDescription = desc
                                    this.selected = (selected == idx)
                                }
                                .padding(2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(
                                Modifier.size(20.dp).clip(CircleShape)
                                    .background(if (today) primary else Color.Transparent),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    dayNum.toString(), fontSize = 11.sp,
                                    color = if (today) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (inc > 0) {
                                    Text("+" + shortWon(inc), fontSize = 9.sp, color = Color(0xFF3B82F6), maxLines = 1)
                                }
                                if (exp > 0) {
                                    Text(
                                        shortWon(exp), fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}