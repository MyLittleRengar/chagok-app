package com.project.autoledger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun InboxScreen(onBack: () -> Unit, onGo: (String) -> Unit) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val scope = rememberCoroutineScope()
    val list by db.inboxDao().all().collectAsState(initial = emptyList())
    val sub = MaterialTheme.colorScheme.onSurfaceVariant

    // 30일이 지난 알림은 정리하고, 화면을 닫을 때 모두 읽음으로 표시
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { db.inboxDao().deleteBefore(System.currentTimeMillis() - 30L * 86_400_000) }
    }
    DisposableEffect(Unit) {
        onDispose { CoroutineScope(Dispatchers.IO).launch { db.inboxDao().markAllRead() } }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 뒤로") }
            Text("알림함", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(
                onClick = { scope.launch(Dispatchers.IO) { db.inboxDao().deleteAll() } },
                enabled = list.isNotEmpty()
            ) { Text("모두 지우기") }
        }

        if (list.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
            ) {
                Text("🔔", style = MaterialTheme.typography.headlineMedium)
                Text("받은 알림이 없어요", color = sub)
                Text(
                    "예산, 이상 지출, 주간 리포트 같은 알림이 이곳에 모여요",
                    style = MaterialTheme.typography.bodySmall, color = sub, modifier = Modifier.padding(top = 4.dp)
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(list, key = { it.id }) { n ->
                    AppCard(Modifier.clickable(enabled = n.tab != null) { n.tab?.let(onGo) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!n.seen) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(n.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(fmtDateTime(n.at), style = MaterialTheme.typography.labelSmall, color = sub)
                        }
                        Text(n.text, style = MaterialTheme.typography.bodyMedium, color = sub, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}