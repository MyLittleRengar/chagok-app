package com.project.autoledger

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

class MainActivity : FragmentActivity() {
    companion object {
        /** 앱 아이콘 바로가기로 열 탭 (0 홈, 1 내역, 2 통계, 3 계획, 4 설정) */
        val requestedTab = MutableStateFlow<Int?>(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppLock.applySecure(this)
        if (savedInstanceState == null) readTab(intent)
        setContent {
            val dark = isAppDark()
            val activity = LocalContext.current as ComponentActivity
            // 앱에서 고른 테마에 맞춰 상태바·내비게이션바 아이콘 색을 맞춤
            DisposableEffect(dark) {
                activity.enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT
                    ) { dark },
                    navigationBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF),
                        android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)
                    ) { dark }
                )
                onDispose {}
            }
            AppTheme { AppRoot() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readTab(intent)
    }

    private fun readTab(i: Intent?) {
        val t = when (i?.getStringExtra("tab")) {
            "tx" -> 1
            "stats" -> 2
            "plan" -> 3
            else -> null
        }
        if (t != null) requestedTab.value = t
    }
}

@Composable
fun AppRoot() {
    val ctx = LocalContext.current
    val owner = ctx as ComponentActivity
    val status by Supa.client.auth.sessionStatus.collectAsState()
    var locked by rememberSaveable { mutableStateOf(AppLock.enabled(ctx)) }

    // 앱을 벗어난 시간을 기록해 두었다가, 돌아왔을 때 설정한 시간이 지났으면 잠금
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) AppLock.markLeft(ctx)
            if (event == Lifecycle.Event.ON_START) {
                if (AppLock.shouldLock(ctx)) locked = true
                AppLock.clearLeft(ctx)
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    if (locked && AppLock.enabled(ctx)) {
        LockScreen(onUnlocked = { locked = false })
    } else {
        when (status) {
            is SessionStatus.Authenticated -> AuthedEntry()
            is SessionStatus.Initializing -> Surface(
                Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            // 인터넷이 없어 토큰 갱신에 실패했더라도 저장된 로그인 정보가 있으면 내역을 보여줌
            else -> if (Supa.client.auth.currentSessionOrNull() != null) AuthedEntry() else LoginScreen()
        }
    }
}

@Composable
private fun NavEmoji(emoji: String, badge: Boolean) {
    if (badge) {
        BadgedBox(badge = { Badge() }) { Text(emoji, fontSize = 20.sp) }
    } else {
        Text(emoji, fontSize = 20.sp)
    }
}

@Composable
fun AuthedEntry() {
    val mfa = Supa.client.auth.mfa
    val status by mfa.statusFlow.collectAsState(initial = mfa.status)
    if (status.enabled && !status.active) MfaScreen() else MainShell()
}

@Composable
fun MainShell() {
    val ctx = LocalContext.current
    val activity = ctx as ComponentActivity
    val scope = rememberCoroutineScope()
    val db = remember { AppDb.get(ctx) }

    // 0 홈, 1 내역, 2 통계, 3 계획, 4 설정
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showCapture by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("all") }
    var selectMode by rememberSaveable { mutableStateOf(false) }
    var ymCode by rememberSaveable { mutableIntStateOf(YM.now().let { it.y * 12 + it.m }) }
    val ym = YM(ymCode / 12, ymCode % 12)

    var editing by remember { mutableStateOf<TxEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var showOnboarding by remember { mutableStateOf(!Onboarding.done(ctx)) }
    var showInbox by rememberSaveable { mutableStateOf(false) }
    var swipeCat by remember { mutableStateOf<TxEntity?>(null) }
    var resumeTick by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }

    // 앱 아이콘 바로가기로 들어왔을 때 해당 탭으로 이동
    val reqTab by MainActivity.requestedTab.collectAsState()
    LaunchedEffect(reqTab) {
        reqTab?.let {
            tab = it
            selectMode = false
            MainActivity.requestedTab.value = null
        }
    }

    // 앱을 열 때마다 동기화하고 수집 상태를 점검. 설정 화면에서 돌아왔을 때도 상태를 다시 확인
    DisposableEffect(activity) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
                SyncWorker.enqueue(ctx)
                HealthWorker.schedule(ctx)
                WeeklyReportWorker.schedule(ctx)
                DailyLimitWorker.schedule(ctx)
                Health.clearIfOn(ctx)
                scope.launch(Dispatchers.IO) { ErrorLog.flush(ctx) }
            }
        }
        activity.lifecycle.addObserver(obs)
        onDispose { activity.lifecycle.removeObserver(obs) }
    }

    val cats by db.catDao().all().collectAsState(initial = emptyList())
    val budgets by db.budgetDao().all().collectAsState(initial = emptyList())
    val unsynced by db.txDao().unsyncedCount().collectAsState(initial = 0)
    val unreadInbox by db.inboxDao().unread().collectAsState(initial = 0)

    val startDay by Period.flow.collectAsState()
    var seenDay by remember { mutableIntStateOf(startDay) }
    LaunchedEffect(startDay) {
        if (startDay != seenDay) {
            seenDay = startDay
            ymCode = YM.now().let { it.y * 12 + it.m }
        }
    }
    val txFlow = remember(ymCode, startDay) { db.txDao().observeBetween(ym.start(), ym.end()) }
    val txs by txFlow.collectAsState(initial = emptyList())

    val catMap = remember(cats) { cats.associateBy { it.id } }
    val budgetTotal = budgets.firstOrNull { it.key == "total" }?.amount ?: 0L
    val accessProblem = remember(resumeTick) { !Health.accessOn(ctx) }

    val deleteTx: (TxEntity) -> Unit = { t ->
        scope.launch {
            withContext(Dispatchers.IO) { TxActions.setDeleted(ctx, t.id, true) }
            val r = snackbar.showSnackbar(
                "내역을 삭제했어요", actionLabel = "실행 취소", duration = SnackbarDuration.Short
            )
            if (r == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { TxActions.setDeleted(ctx, t.id, false) }
            }
        }
    }
    val bulkCategory: (List<String>, String?) -> Unit = { ids, cat ->
        scope.launch {
            withContext(Dispatchers.IO) { TxActions.bulkCategory(ctx, ids, cat) }
            snackbar.showSnackbar("${ids.size}건의 카테고리를 바꿨어요")
        }
    }
    val bulkDelete: (List<String>) -> Unit = { ids ->
        scope.launch {
            withContext(Dispatchers.IO) { TxActions.bulkDelete(ctx, ids, true) }
            val r = snackbar.showSnackbar(
                "${ids.size}건을 삭제했어요", actionLabel = "실행 취소", duration = SnackbarDuration.Short
            )
            if (r == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { TxActions.bulkDelete(ctx, ids, false) }
            }
        }
    }
    val bulkType: (List<String>, String) -> Unit = { ids, type ->
        scope.launch {
            withContext(Dispatchers.IO) { TxActions.bulkType(ctx, ids, type) }
            snackbar.showSnackbar(
                if (type == "transfer") "${ids.size}건을 이체로 표시했어요"
                else "${ids.size}건의 이체 표시를 해제했어요"
            )
        }
    }
    val openEditor: (TxEntity?) -> Unit = { editing = it; showEditor = true }

    BackHandler(enabled = selectMode) { selectMode = false }

    if (showOnboarding) {
        OnboardingScreen(onFinish = {
            Onboarding.setDone(ctx)
            showOnboarding = false
        })

    } else if (showInbox) {
        BackHandler { showInbox = false }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.navigationBarsPadding()) {
                InboxScreen(
                    onBack = { showInbox = false },
                    onGo = { name ->
                        showInbox = false
                        tab = when (name) { "tx" -> 1; "stats" -> 2; "plan" -> 3; else -> tab }
                    }
                )
            }
        }
    } else if (showCapture) {
        BackHandler { showCapture = false }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.navigationBarsPadding()) {
                CaptureScreen(onBack = { showCapture = false })
            }
        }
    } else {
        val wide = LocalConfiguration.current.screenWidthDp >= 600
        val navItems = listOf("🏠" to "홈", "🧾" to "내역", "📊" to "통계", "🎯" to "계획", "⚙️" to "설정")

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            floatingActionButton = {
                if (tab <= 2 && !selectMode) {
                    FloatingActionButton(
                        onClick = { openEditor(null) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) { Text("+", fontSize = 28.sp, fontWeight = FontWeight.Medium) }
                }
            },
            bottomBar = {
                if (!wide) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        navItems.forEachIndexed { i, (emoji, label) ->
                            NavigationBarItem(
                                selected = tab == i,
                                onClick = {
                                    tab = i
                                    if (i != 1) selectMode = false
                                },
                                icon = { NavEmoji(emoji, i == 4 && (accessProblem || unreadInbox > 0)) },
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }
                }
            }
        ) { inner ->
            Row(Modifier.padding(inner).fillMaxSize()) {
                if (wide) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets(0, 0, 0, 0)
                    ) {
                        Spacer(Modifier.weight(1f))
                        navItems.forEachIndexed { i, (emoji, label) ->
                            NavigationRailItem(
                                selected = tab == i,
                                onClick = {
                                    tab = i
                                    if (i != 1) selectMode = false
                                },
                                icon = { NavEmoji(emoji, i == 4 && (accessProblem || unreadInbox > 0)) },
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 900.dp).fillMaxSize()) {
                        when (tab) {
                            0 -> HomeScreen(
                                ym = ym, onMonth = { ymCode = it.y * 12 + it.m },
                                txs = txs, catMap = catMap, budgetTotal = budgetTotal,
                                onOpen = { openEditor(it) },
                                onSeeAll = { filter = "all"; tab = 1 },
                                onUncat = { filter = "uncat"; tab = 1 }
                            )
                            1 -> TxScreen(
                                ym = ym, onMonth = { ymCode = it.y * 12 + it.m },
                                txs = txs, cats = cats, catMap = catMap,
                                filter = filter, onFilter = { filter = it },
                                selectMode = selectMode, onSelectMode = { selectMode = it },
                                onOpen = { openEditor(it) },
                                onBulkCategory = bulkCategory,
                                onBulkDelete = bulkDelete,
                                onBulkType = bulkType,
                                onSwipeDelete = deleteTx,
                                onSwipeCategory = { swipeCat = it }
                            )
                            2 -> StatsScreen(
                                ym = ym, onMonth = { ymCode = it.y * 12 + it.m },
                                txs = txs, catMap = catMap
                            )
                            3 -> PlanScreen(
                                ym = ym, onMonth = { ymCode = it.y * 12 + it.m },
                                txs = txs, cats = cats, catMap = catMap, budgets = budgets
                            )
                            else -> SettingsScreen(
                                resumeTick = resumeTick, unsynced = unsynced,
                                unreadInbox = unreadInbox,
                                onOpenInbox = { showInbox = true },
                                onOpenCapture = { showCapture = true },
                                onShowOnboarding = { showOnboarding = true }
                            )
                        }
                    }
                }
            }
        }

        if (showEditor) {
            val target = editing
            key(target?.id ?: "new") {
                TxEditor(
                    tx = target,
                    cats = cats,
                    onDismiss = { showEditor = false },
                    onSave = { form ->
                        showEditor = false
                        scope.launch(Dispatchers.IO) { TxActions.save(ctx, target, form) }
                    },
                    onDelete = { t ->
                        showEditor = false
                        deleteTx(t)
                    }
                )
            }
        }
        else {
            swipeCat?.let { t ->
                CategoryPickDialog(
                    tx = t, cats = cats,
                    onPick = { catId ->
                        swipeCat = null
                        scope.launch(Dispatchers.IO) {
                            TxActions.save(ctx, t, TxForm(t.type, t.amount, t.merchant, catId, t.occurredAt, t.memo))
                        }
                    },
                    onDismiss = { swipeCat = null }
                )
            }

            Detail.target?.let { d ->
                DetailSheet(target = d, catMap = catMap, onDismiss = { Detail.close() })
            }
        }
    }
}