package com.project.autoledger

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 월 시작일. 웹 설정에서 바꾸면 동기화할 때 앱에도 반영됩니다. */
object Period {
    private val _day = MutableStateFlow(1)
    val flow: StateFlow<Int> = _day
    val day: Int get() = _day.value

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("chagok_period", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        _day.value = prefs(ctx).getInt("startDay", 1).coerceIn(1, 28)
    }

    fun set(ctx: Context, d: Int) {
        val v = d.coerceIn(1, 28)
        prefs(ctx).edit().putInt("startDay", v).apply()
        _day.value = v
    }
}