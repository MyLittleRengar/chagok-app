package com.project.autoledger

import android.app.Activity
import android.content.Context
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

object AppLock {
    private const val AUTH =
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private fun p(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("chagok_lock", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = p(ctx).getBoolean("enabled", false)
    fun setEnabled(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("enabled", v).apply()

    fun timeoutMs(ctx: Context) = p(ctx).getLong("timeout", 60_000L)
    fun setTimeoutMs(ctx: Context, v: Long) = p(ctx).edit().putLong("timeout", v).apply()

    fun markLeft(ctx: Context) = p(ctx).edit().putLong("left", System.currentTimeMillis()).apply()
    fun clearLeft(ctx: Context) = p(ctx).edit().putLong("left", 0L).apply()

    fun shouldLock(ctx: Context): Boolean {
        if (!enabled(ctx)) return false
        val left = p(ctx).getLong("left", 0L)
        if (left == 0L) return false
        return System.currentTimeMillis() - left >= timeoutMs(ctx)
    }

    fun available(ctx: Context): Boolean =
        BiometricManager.from(ctx).canAuthenticate(AUTH) == BiometricManager.BIOMETRIC_SUCCESS

    // 잠금이 켜져 있으면 최근 앱 화면에서 내용을 가리고 스크린샷을 막음
    fun applySecure(activity: Activity) {
        if (enabled(activity)) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun authenticate(activity: FragmentActivity, title: String, onDone: (Boolean) -> Unit) {
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) =
                    onDone(true)

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) =
                    onDone(false)
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setAllowedAuthenticators(AUTH)
            .build()
        prompt.authenticate(info)
    }
}

@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as FragmentActivity
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(tick) {
        // 기기 잠금이 해제되어 인증할 수단이 없다면 잠글 의미가 없으므로 통과
        if (!AppLock.available(ctx)) {
            onUnlocked()
        } else {
            AppLock.authenticate(activity, "차곡 잠금 해제") { ok -> if (ok) onUnlocked() }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AppLogo(72.dp)
            Spacer(Modifier.height(16.dp))
            Text("차곡", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "잠겨 있어요",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(Modifier.height(28.dp))
            GradientButton(
                text = "잠금 해제",
                onClick = { tick++ },
                modifier = Modifier.widthIn(min = 200.dp)
            )
        }
    }
}