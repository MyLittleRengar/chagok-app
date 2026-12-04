package com.project.autoledger

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 화면 읽기 프로그램이 읽을 금액 (가리기를 켰다면 금액 대신 안내) */
fun spokenWon(n: Long): String = if (MaskPref.on) "금액 숨김" else won(n)

@Composable
fun A11yCard() {
    val ctx = LocalContext.current
    AppCard {
        Text("접근성", fontWeight = FontWeight.Bold)
        Text(
            "글꼴 크기를 키우거나 TalkBack을 켜도 앱이 잘 보이고 읽히도록 맞췄어요. 불편한 화면이 있으면 알려 주세요.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { ctx.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) },
                shape = RoundedCornerShape(14.dp)
            ) { Text("글꼴·화면 설정") }
            OutlinedButton(
                onClick = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                shape = RoundedCornerShape(14.dp)
            ) { Text("접근성 설정") }
        }
    }
}