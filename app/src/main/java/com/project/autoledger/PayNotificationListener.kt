package com.project.autoledger

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PayNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        Health.clearIfOn(applicationContext)
        // 오래된 수집 기록 정리 (7일)
        scope.launch {
            try {
                AppDb.get(applicationContext).captureDao()
                    .deleteBefore(System.currentTimeMillis() - RETENTION_MS)
            } catch (e: Exception) {
                Log.e("NOTI", "기록 정리 실패: ${e.message}")
            }
        }
    }

    override fun onListenerDisconnected() {
        // 접근이 꺼졌다면 경고하고, 일시적인 끊김이라면 다시 연결을 요청
        Health.warnIfOff(applicationContext)
        try {
            requestRebind(ComponentName(this, PayNotificationListener::class.java))
        } catch (e: Exception) {
            Log.e("NOTI", "재연결 요청 실패: ${e.message}")
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg == packageName) return

        val ex = sbn.notification.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString()

        val isStatic = TARGET_PREFIXES.any { pkg.startsWith(it) }
        // 목록 밖 앱은 결제 알림처럼 보일 때만 후보로 취급 (그 외 알림은 즉시 무시)
        if (!isStatic && !Ingest.looksLikePayment(title, text)) return

        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val isTarget = isStatic || run {
                    // 후보 앱에는 패키지명과 횟수만 기록하고, 알림 내용은 저장하지 않음
                    val dao = AppDb.get(applicationContext).candidateDao()
                    dao.insertIfAbsent(CandidateEntity(pkg, 0, now, CandidateState.NEW))
                    dao.touch(pkg, now)
                    dao.get(pkg)?.state == CandidateState.ADDED
                }
                if (isTarget) Ingest.process(applicationContext, pkg, title, text)
            } catch (e: Exception) {
                Log.e("NOTI", "처리 실패 pkg=$pkg: ${e.message}")
            }
        }
    }

    companion object {
        const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000

        // 제가 추정한 접두어입니다. 틀려도 '후보 앱' 화면에서 실제 앱을 추가할 수 있어요.
        val TARGET_PREFIXES = listOf(
            "com.kbcard",            // KB Pay
            "com.kbstar",            // KB스타뱅킹
            "com.shcard",            // 신한 카드
            "com.shinhan",           // 신한 SOL
            "com.kakaobank",         // 카카오뱅크
            "viva.republica.toss",   // 토스
            "com.kakaopay",          // 카카오페이
            "com.naverfin",          // 네이버페이
            "com.nonghyup", "nh.",   // 농협
            "kr.co.dgb", "com.dgb"   // iM뱅크
        )
    }
}