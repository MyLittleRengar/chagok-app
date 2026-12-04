package com.project.autoledger

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

/** 공유받은 승인 문구에서 입력 창 초안을 만듦 (추측 기반이라 확인 후 저장) */
object ShareParse {
    private val AMOUNT = Regex("""([0-9][0-9,]*)\s*원""")
    private val DATETIME = Regex("""(\d{1,2})/(\d{1,2})\s+(\d{1,2}):(\d{2})""")
    private val AFTER_TIME = Regex("""\d{1,2}:\d{2}\s+([^\n]+?)(?=\s*(?:누적|잔액|한도)|\s*\n|\s*\z)""")
    private val SKIP_BEFORE = listOf("잔액", "누적", "한도", "잔고")

    fun draft(text: String): TxForm {
        val p = Parser.parse(null, text)
        val amount = p?.amount ?: AMOUNT.findAll(text).firstNotNullOfOrNull { m ->
            val before = text.substring(maxOf(0, m.range.first - 6), m.range.first)
            if (SKIP_BEFORE.any { before.contains(it) }) null
            else m.groupValues[1].replace(",", "").toLongOrNull()
        } ?: 0L
        val type = p?.type ?: if (text.contains("입금")) "income" else "expense"
        val merchant = p?.merchant?.takeIf { it != "확인 필요" }
            ?: AFTER_TIME.find(text)?.groupValues?.get(1)?.replace(AMOUNT, "")?.trim()?.take(40)
            ?: ""
        return TxForm(type, amount, merchant, null, guessTime(text), "")
    }

    private fun guessTime(text: String): Long {
        val now = System.currentTimeMillis()
        val m = DATETIME.find(text) ?: return now
        val g = m.destructured.toList().map { it.toIntOrNull() ?: return now }
        val (mo, d, h, mi) = g
        if (mo !in 1..12 || d !in 1..31 || h !in 0..23 || mi !in 0..59) return now
        fun at(year: Int) = Calendar.getInstance().apply {
            isLenient = false
            clear()
            set(year, mo - 1, d, h, mi, 0)
        }.timeInMillis
        val y = Calendar.getInstance().get(Calendar.YEAR)
        return runCatching {
            val t = at(y)
            if (t > now + 86_400_000L) at(y - 1) else t
        }.getOrDefault(now)
    }
}

class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shared = (intent?.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: "").toString().take(2000)
        if (shared.isBlank()) {
            Toast.makeText(this, "공유된 문구가 없어요", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        setContent { AppTheme { ShareSheet(shared, onClose = { finish() }) } }
    }
}

@Composable
private fun ShareSheet(text: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val cats by db.catDao().all().collectAsState(initial = emptyList())
    val draft = remember(text) { ShareParse.draft(text) }
    val hint = remember(text) { Mask.apply(text) }

    TxEditor(
        tx = null,
        cats = cats,
        onDismiss = onClose,
        onSave = { form ->
            val app = ctx.applicationContext
            // 화면이 닫혀도 저장이 끝나도록 별도 범위에서 실행
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { TxActions.save(app, null, form) }
            Toast.makeText(app, "저장했어요", Toast.LENGTH_SHORT).show()
            onClose()
        },
        onDelete = { onClose() },
        draft = draft,
        hint = hint
    )
}