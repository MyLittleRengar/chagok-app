package com.project.autoledger

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.widget.Toast
import java.time.LocalDate
import java.time.ZoneOffset

object CalAdd {
    /** 매월 같은 날 반복. 29~31일은 짧은 달이면 그 달의 마지막 날로 */
    fun rule(day: Int, count: Int? = null): String {
        val d = day.coerceIn(1, 31)
        val by = if (d <= 28) "BYMONTHDAY=$d" else "BYMONTHDAY=${(28..d).joinToString(",")};BYSETPOS=-1"
        return "FREQ=MONTHLY;$by" + (count?.let { ";COUNT=$it" } ?: "")
    }

    /** 캘린더 앱의 일정 입력 창을 미리 채워서 엶 (캘린더 권한 불필요) */
    fun addPayment(
        ctx: Context, name: String, amount: Long, income: Boolean, tag: String, date: LocalDate, rrule: String?
    ) {
        val emoji = if (income) "💰" else if (tag == "대출") "🏠" else if (tag == "할부") "📦" else "🔁"
        val amt = if (MaskPref.on) "" else " ${if (income) "+" else "-"}${won(amount)}"
        // 종일 일정은 UTC 자정이 어느 앱에서든 같은 날짜로 읽힘
        val ms = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val i = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, ms)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, ms + 86_400_000L)
            .putExtra(CalendarContract.Events.TITLE, "$emoji $name$amt")
            .putExtra(CalendarContract.Events.DESCRIPTION, "차곡 · $tag")
            .putExtra(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_FREE)
        if (rrule != null) i.putExtra(CalendarContract.Events.RRULE, rrule)
        try {
            ctx.startActivity(i)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "일정을 추가할 캘린더 앱을 찾지 못했어요", Toast.LENGTH_SHORT).show()
        }
    }
}