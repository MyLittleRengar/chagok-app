package com.project.autoledger

import androidx.compose.ui.graphics.Color
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun won(n: Long): String = if (MaskPref.on) "•••••원" else "%,d원".format(n)

fun shortWon(n: Long): String {
    if (MaskPref.on) return "•••"
    if (n < 10_000) return "%,d".format(n)
    val m = Math.round(n / 1000.0) / 10.0
    return if (m % 1.0 == 0.0) "%,d만".format(m.toLong()) else "%,.1f만".format(m)
}

private val EMOJI = mapOf(
    "식비" to "🍚", "카페" to "☕", "편의점" to "🏪", "교통" to "🚇", "쇼핑" to "🛍️",
    "생활" to "🏠", "의료" to "💊", "문화/여가" to "🎬", "구독" to "📺", "기타" to "✨"
)

fun emojiOf(name: String?): String = (name?.let { EMOJI[it] }) ?: "💳"

fun hexColor(hex: String?): Color = try {
    Color(android.graphics.Color.parseColor(hex ?: "#9ca3af"))
} catch (e: Exception) {
    Color(0xFF9CA3AF)
}

/** m은 0~11. 월 시작일이 25일이면 YM(2026, 10)은 11월 25일 ~ 12월 24일이에요 */
data class YM(val y: Int, val m: Int) {
    fun start(): Long =
        Calendar.getInstance().apply { clear(); set(y, m, Period.day, 0, 0, 0) }.timeInMillis

    fun end(): Long = next().start()
    fun next() = if (m == 11) YM(y + 1, 0) else YM(y, m + 1)
    fun prev() = if (m == 0) YM(y - 1, 11) else YM(y, m - 1)
    fun label(): String = "%d.%02d".format(y, m + 1)
    fun daysIn(): Int = Math.round((end() - start()) / 86_400_000.0).toInt()

    fun rangeLabel(): String? {
        if (Period.day == 1) return null
        val a = Calendar.getInstance().apply { timeInMillis = start() }
        val b = Calendar.getInstance().apply { timeInMillis = end() - 1 }
        return "%d.%d ~ %d.%d".format(
            a.get(Calendar.MONTH) + 1, a.get(Calendar.DAY_OF_MONTH),
            b.get(Calendar.MONTH) + 1, b.get(Calendar.DAY_OF_MONTH)
        )
    }

    companion object {
        fun now(): YM {
            val c = Calendar.getInstance()
            val base = YM(c.get(Calendar.YEAR), c.get(Calendar.MONTH))
            return if (c.get(Calendar.DAY_OF_MONTH) >= Period.day) base else base.prev()
        }
    }
}

fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** 오늘이면 0, 어제면 1 */
fun dayDiff(ms: Long, now: Long = System.currentTimeMillis()): Int =
    Math.round((startOfDay(now) - startOfDay(ms)) / 86_400_000.0).toInt()

fun dayLabel(ms: Long): String = when (dayDiff(ms)) {
    0 -> "오늘"
    1 -> "어제"
    else -> SimpleDateFormat("M월 d일 (E)", Locale.KOREA).format(Date(ms))
}

fun fmtTime(ms: Long): String = SimpleDateFormat("HH:mm", Locale.KOREA).format(Date(ms))
fun fmtDateTime(ms: Long): String = SimpleDateFormat("M월 d일 (E) HH:mm", Locale.KOREA).format(Date(ms))

/** base의 시각(시:분)은 그대로 두고 날짜만 n일 전으로 */
fun shiftToDaysAgo(base: Long, n: Int): Long {
    val t = Calendar.getInstance().apply { timeInMillis = base }
    return Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -n)
        set(Calendar.HOUR_OF_DAY, t.get(Calendar.HOUR_OF_DAY))
        set(Calendar.MINUTE, t.get(Calendar.MINUTE))
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

fun YM.shift(n: Int): YM {
    val t = y * 12 + m + n
    return YM(t / 12, t % 12)
}

/** 시각이 속한 기간 (월 시작일 기준) */
fun ymOf(ms: Long): YM {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val base = YM(c.get(Calendar.YEAR), c.get(Calendar.MONTH))
    return if (c.get(Calendar.DAY_OF_MONTH) >= Period.day) base else base.prev()
}

/** 올해가 아니면 연도를 붙인 날짜 */
fun dayLabelY(ms: Long): String {
    val thisYear = Calendar.getInstance().get(Calendar.YEAR)
    val y = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.YEAR)
    return if (y == thisYear) dayLabel(ms)
    else SimpleDateFormat("yyyy년 M월 d일 (E)", Locale.KOREA).format(Date(ms))
}