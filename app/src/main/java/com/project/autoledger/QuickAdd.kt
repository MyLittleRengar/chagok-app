package com.project.autoledger

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class QuickAddActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { QuickAddSheet(onClose = { finish() }) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickAddSheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val cats by db.catDao().all().collectAsState(initial = emptyList())
    var amountText by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) {
        delay(350)
        runCatching { focus.requestFocus() }
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.imePadding().navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("빠른 입력", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "현금처럼 알림이 오지 않는 지출을 바로 기록해요",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = amountText,
                onValueChange = { v -> amountText = v.filter { it.isDigit() }.take(12) },
                label = { Text("금액") }, suffix = { Text("원") }, singleLine = true,
                supportingText = { amountText.toLongOrNull()?.let { Text(won(it)) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
            )
            OutlinedTextField(
                value = merchant, onValueChange = { merchant = it },
                label = { Text("가맹점 / 내용 (비우면 '현금')") }, singleLine = true,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = categoryId == null, onClick = { categoryId = null },
                        label = { Text("미분류") }
                    )
                }
                items(cats, key = { it.id }) { c ->
                    FilterChip(
                        selected = categoryId == c.id, onClick = { categoryId = c.id },
                        label = { Text("${emojiOf(c.name)} ${c.name}") }
                    )
                }
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            GradientButton(
                text = "저장", modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val amt = amountText.toLongOrNull() ?: 0L
                    if (amt <= 0L) {
                        error = "금액을 입력해 주세요"
                    } else {
                        val form = TxForm(
                            "expense", amt, merchant.trim().ifEmpty { "현금" },
                            categoryId, System.currentTimeMillis(), ""
                        )
                        val app = ctx.applicationContext
                        // 화면이 닫혀도 저장이 끝나도록 별도 범위에서 실행
                        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                            TxActions.save(app, null, form)
                        }
                        Toast.makeText(app, "저장했어요", Toast.LENGTH_SHORT).show()
                        onClose()
                    }
                }
            )
        }
    }
}

class QuickAddTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "빠른 입력"
            icon = Icon.createWithResource(this@QuickAddTileService, R.drawable.ic_tile_add)
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { launch() } else launch()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launch() {
        val intent = Intent(this, QuickAddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

private fun pinWidget(ctx: Context, cls: Class<*>, onFail: () -> Unit) {
    val mgr = AppWidgetManager.getInstance(ctx)
    if (mgr.isRequestPinAppWidgetSupported) {
        mgr.requestPinAppWidget(ComponentName(ctx, cls), null, null)
    } else {
        onFail()
    }
}

@Composable
fun QuickAccessCard() {
    val ctx = LocalContext.current
    var msg by remember { mutableStateOf<String?>(null) }
    val fail = { msg = "홈 화면을 길게 눌러 위젯 목록에서 '차곡'을 추가해 주세요" }

    AppCard {
        Text("빠른 입력 · 위젯", fontWeight = FontWeight.Bold)
        Text(
            "현금 지출을 알림창이나 홈 화면에서 바로 기록하고, 홈 화면에서 지출 현황을 확인해요",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            shape = RoundedCornerShape(14.dp),
            onClick = {
                if (Build.VERSION.SDK_INT >= 33) {
                    val sbm = ctx.getSystemService(StatusBarManager::class.java)
                    sbm.requestAddTileService(
                        ComponentName(ctx, QuickAddTileService::class.java),
                        "빠른 입력",
                        Icon.createWithResource(ctx, R.drawable.ic_tile_add),
                        ContextCompat.getMainExecutor(ctx)
                    ) { }
                } else {
                    msg = "상단 알림창을 내려 편집(연필) 아이콘을 누른 뒤 '빠른 입력' 타일을 끌어다 놓아 주세요"
                }
            }
        ) { Text("알림창 타일 추가") }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                shape = RoundedCornerShape(14.dp),
                onClick = { pinWidget(ctx, SpendWidget::class.java, fail) }
            ) { Text("지출 위젯") }
            OutlinedButton(
                shape = RoundedCornerShape(14.dp),
                onClick = { pinWidget(ctx, TodayWidget::class.java, fail) }
            ) { Text("오늘 위젯") }
            OutlinedButton(
                shape = RoundedCornerShape(14.dp),
                onClick = { pinWidget(ctx, BudgetWidget::class.java, fail) }
            ) { Text("예산 위젯") }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                shape = RoundedCornerShape(14.dp),
                onClick = { pinWidget(ctx, CalendarWidget::class.java, fail) }
            ) { Text("달력 위젯") }
            OutlinedButton(
                shape = RoundedCornerShape(14.dp),
                onClick = { pinWidget(ctx, FavWidget::class.java, fail) }
            ) { Text("즐겨찾기 위젯") }
        }
        msg?.let {
            Text(
                it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}