package com.project.autoledger

import android.content.Context
import java.security.MessageDigest

enum class Outcome { SAVED, SAVED_CHECK, DUPLICATE, CANCELED, NO_MATCH }

object Ingest {
    /** 결제 알림처럼 보이는지 (금액 '원'과 결제 관련 단어가 모두 있는지) */
    fun looksLikePayment(title: String?, text: String?): Boolean {
        val s = listOfNotNull(title, text).joinToString(" ")
        return s.contains("원") && listOf("승인", "결제", "출금", "입금", "사용").any { s.contains(it) }
    }

    /** 저장을 시도하고, 결과를 수집 기록에도 남김 */
    suspend fun process(ctx: Context, pkg: String, title: String?, text: String?): Outcome {
        val outcome = handle(ctx, pkg, title, text)
        // 카드/은행 앱의 광고성 푸시처럼 결제와 무관한 알림은 기록하지 않음
        if (outcome == Outcome.NO_MATCH && !looksLikePayment(title, text)) return outcome
        AppDb.get(ctx).captureDao().insert(
            CaptureEntity(
                pkg = pkg,
                title = Mask.apply(title),
                text = Mask.apply(text),
                status = outcome.name.lowercase(),
                receivedAt = System.currentTimeMillis()
            )
        )
        return outcome
    }

    private suspend fun handle(ctx: Context, pkg: String, title: String?, text: String?): Outcome {
        val p = Parser.parse(title, text)
        if (p == null) {
            val canceled = listOfNotNull(title, text).any { it.contains("취소") }
            return if (canceled) Outcome.CANCELED else Outcome.NO_MATCH
        }
        val now = System.currentTimeMillis()
        val hash = sha256("${p.amount}|${p.merchant}|${now / 60_000}")   // 분 단위 중복 방지
        val rowId = AppDb.get(ctx).txDao().insert(
            TxEntity(
                amount = p.amount, type = p.type, merchant = p.merchant,
                cardName = pkg, occurredAt = now, dedupeHash = hash
            )
        )
        if (rowId == -1L) return Outcome.DUPLICATE
        SyncWorker.enqueue(ctx)
        return if (p.merchant == "확인 필요") Outcome.SAVED_CHECK else Outcome.SAVED
    }

    private fun sha256(s: String) = MessageDigest.getInstance("SHA-256")
        .digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}