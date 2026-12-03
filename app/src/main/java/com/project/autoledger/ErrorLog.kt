package com.project.autoledger

import android.app.Application
import android.content.Context
import android.util.Log
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class ErrUp(val source: String, val message: String, val detail: String)

object ErrorLog {
    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("chagok_errors", Context.MODE_PRIVATE)

    /** 앱이 강제 종료되기 직전에 오류를 폰에 적어 두고, 다음에 켤 때 서버로 올림 */
    fun install(app: Application) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                prefs(app).edit()
                    .putString("msg", "${e.javaClass.simpleName}: ${e.message ?: ""}")
                    .putString("detail", Log.getStackTraceString(e))
                    .commit()
            }
            prev?.uncaughtException(t, e)
        }
    }

    suspend fun flush(ctx: Context) = withContext(Dispatchers.IO) {
        val p = prefs(ctx)
        val msg = p.getString("msg", null) ?: return@withContext
        val detail = p.getString("detail", "") ?: ""
        val ok = runCatching {
            Supa.client.from("error_log").insert(ErrUp("app", msg.take(500), detail.take(2000)))
        }.isSuccess
        if (ok) p.edit().clear().commit()
    }
}