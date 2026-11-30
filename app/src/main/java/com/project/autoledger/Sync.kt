package com.project.autoledger

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.OffsetDateTime

// 기본값이 없는 필드는 null이어도 항상 서버로 전송됨 (삭제 취소 시 deleted_at: null 전달에 필요)
@Serializable
data class TxUp(
    val id: String,
    val amount: Long,
    val type: String,
    val merchant: String,
    @SerialName("category_id") val categoryId: String?,
    @SerialName("card_name") val cardName: String,
    @SerialName("occurred_at") val occurredAt: String,
    val memo: String,
    val tags: List<String>,
    val source: String,
    @SerialName("dedupe_hash") val dedupeHash: String,
    @SerialName("deleted_at") val deletedAt: String?
)

@Serializable
data class TxEdit(
    val amount: Long,
    val type: String,
    val merchant: String,
    @SerialName("category_id") val categoryId: String?,
    @SerialName("occurred_at") val occurredAt: String,
    val memo: String,
    val tags: List<String>,
    @SerialName("deleted_at") val deletedAt: String?
)

@Serializable
data class TxDown(
    val id: String,
    val amount: Long,
    val type: String,
    val merchant: String,
    @SerialName("category_id") val categoryId: String? = null,
    @SerialName("card_name") val cardName: String? = null,
    @SerialName("occurred_at") val occurredAt: String,
    val memo: String? = null,
    val tags: List<String>? = null,
    val source: String = "notification",
    @SerialName("dedupe_hash") val dedupeHash: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null
)

@Serializable
data class CatDown(val id: String, val name: String, val color: String? = null, val kind: String = "expense")

@Serializable
data class BudgetDown(val key: String, val amount: Long)

@Serializable
data class SettingsDown(@SerialName("month_start_day") val monthStartDay: Int)

@Serializable
data class RuleUp(val keyword: String, @SerialName("category_id") val categoryId: String)

sealed class SyncResult {
    data class Ok(val pushed: Int, val pulled: Int) : SyncResult()
    data class Fail(val message: String) : SyncResult()
    data object NotSignedIn : SyncResult()
}

class SyncPrefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("chagok_sync", Context.MODE_PRIVATE)

    var ownerUid: String?
        get() = p.getString("owner", null)
        set(v) { p.edit().putString("owner", v).apply() }

    var lastSyncAt: Long
        get() = p.getLong("lastSyncAt", 0L)
        set(v) { p.edit().putLong("lastSyncAt", v).apply() }

    fun lastPull(uid: String): Long = p.getLong("pull_$uid", 0L)
    fun setLastPull(uid: String, v: Long) { p.edit().putLong("pull_$uid", v).apply() }
    fun resetPull(uid: String) { p.edit().remove("pull_$uid").apply() }
}


private fun String.tagList(): List<String> = split(",").map { it.trim() }.filter { it.isNotEmpty() }

private fun TxEntity.toUp() = TxUp(
    id = id, amount = amount, type = type, merchant = merchant,
    categoryId = categoryId, cardName = cardName,
    occurredAt = Instant.ofEpochMilli(occurredAt).toString(),
    memo = memo, tags = tags.tagList(), source = source, dedupeHash = dedupeHash,
    deletedAt = if (deleted) Instant.ofEpochMilli(editedAt).toString() else null
)

private fun TxEntity.toEdit() = TxEdit(
    amount = amount, type = type, merchant = merchant, categoryId = categoryId,
    occurredAt = Instant.ofEpochMilli(occurredAt).toString(),
    memo = memo, tags = tags.tagList(),
    deletedAt = if (deleted) Instant.ofEpochMilli(editedAt).toString() else null
)

private fun TxDown.toEntity(updatedMs: Long) = TxEntity(
    id = id, amount = amount, type = type, merchant = merchant,
    cardName = cardName ?: "",
    occurredAt = OffsetDateTime.parse(occurredAt).toInstant().toEpochMilli(),
    dedupeHash = dedupeHash,
    synced = true, onServer = true, deleted = deletedAt != null,
    categoryId = categoryId, memo = memo ?: "",
    tags = (tags ?: emptyList()).joinToString(","),
    source = source, editedAt = updatedMs
)

object SyncEngine {
    private const val PAGE = 500L
    private const val OVERLAP_MS = 5 * 60 * 1000L   // 커밋이 늦게 반영된 변경도 놓치지 않도록 5분 겹쳐서 조회

    private val mutex = Mutex()
    private val _running = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)
    val running: StateFlow<Boolean> = _running
    val error: StateFlow<String?> = _error

    suspend fun run(ctx: Context): SyncResult = mutex.withLock {
        _running.value = true
        try {
            val r = runLocked(ctx)
            _error.value = (r as? SyncResult.Fail)?.message
            r
        } finally {
            _running.value = false
        }
    }

    private suspend fun runLocked(ctx: Context): SyncResult = withContext(Dispatchers.IO) {
        val auth = Supa.client.auth
        auth.awaitInitialization()
        val uid = auth.currentUserOrNull()?.id ?: return@withContext SyncResult.NotSignedIn

        val db = AppDb.get(ctx)
        val prefs = SyncPrefs(ctx)

        // 다른 계정으로 로그인했다면 이전 계정의 폰 내 데이터를 비움
        val owner = prefs.ownerUid
        if (owner != null && owner != uid) {
            db.txDao().deleteAll()
            db.catDao().deleteAll()
            db.budgetDao().deleteAll()
            prefs.resetPull(owner)
        }
        prefs.ownerUid = uid

        try {
            val pushed = push(db)
            val pulled = pull(ctx, db, prefs, uid)
            prefs.lastSyncAt = System.currentTimeMillis()
            try {
                Alerts.afterSync(ctx)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ALERT", "알림 판단 실패: ${e.message}")
            }
            runCatching { WidgetUpdater.refresh(ctx) }
            SyncResult.Ok(pushed, pulled)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SYNC", "동기화 실패: ${e.message}")
            SyncResult.Fail((e.message ?: "동기화에 실패했어요").take(160))
        }
    }

    // 폰에서 만든/고친 내역을 서버로 올림
    private suspend fun push(db: AppDb): Int {
        val dao = db.txDao()
        var total = 0
        repeat(5) {
            val pending = dao.pending()
            if (pending.isEmpty()) return total

            val fresh = pending.filter { !it.onServer }
            val edits = pending.filter { it.onServer }

            if (fresh.isNotEmpty()) {
                Supa.client.from("transactions").upsert(fresh.map { it.toUp() }) {
                    onConflict = "user_id,dedupe_hash"
                    ignoreDuplicates = true
                }
                fresh.forEach { dao.markSynced(it.id, it.editedAt) }
            }
            for (e in edits) {
                Supa.client.from("transactions").update(e.toEdit()) {
                    filter { eq("id", e.id) }
                }
                dao.markSynced(e.id, e.editedAt)
            }
            total += pending.size
        }
        return total
    }

    // 서버에서 바뀐 내역, 카테고리, 예산을 받아옴
    private suspend fun pull(ctx: Context, db: AppDb, prefs: SyncPrefs, uid: String): Int {
        val dao = db.txDao()
        val sinceMs = prefs.lastPull(uid)
        val since = Instant.ofEpochMilli(sinceMs).toString()
        var maxMs = sinceMs
        var count = 0
        var from = 0L

        while (true) {
            val rows = Supa.client.from("transactions").select(
                Columns.list(
                    "id", "amount", "type", "merchant", "category_id", "card_name",
                    "occurred_at", "memo", "tags", "source", "dedupe_hash",
                    "updated_at", "deleted_at"
                )
            ) {
                filter { gt("updated_at", since) }
                order("updated_at", Order.ASCENDING)
                order("id", Order.ASCENDING)
                range(from..(from + PAGE - 1))
            }.decodeList<TxDown>()

            for (r in rows) {
                val ms = OffsetDateTime.parse(r.updatedAt).toInstant().toEpochMilli()
                if (ms > maxMs) maxMs = ms
                val local = dao.get(r.id)
                if (local != null && !local.synced) continue   // 아직 올리지 못한 폰의 수정은 보존
                dao.upsert(r.toEntity(ms))
                count++
            }
            if (rows.size < PAGE) break
            from += PAGE
        }

        val cats = Supa.client.from("categories")
            .select(Columns.list("id", "name", "color", "kind")) { order("created_at", Order.ASCENDING) }
            .decodeList<CatDown>()
        db.withTransaction {
            db.catDao().deleteAll()
            db.catDao().insertAll(cats.map { CatEntity(it.id, it.name, it.color, it.kind) })
        }

        val budgets = Supa.client.from("budgets")
            .select(Columns.list("key", "amount"))
            .decodeList<BudgetDown>()
        db.withTransaction {
            db.budgetDao().deleteAll()
            db.favDao().deleteAll()
            db.budgetDao().insertAll(budgets.map { BudgetEntity(it.key, it.amount) })
        }

        Favs.refresh(ctx)
        try {
            val st = Supa.client.from("user_settings")
                .select(Columns.list("month_start_day")).decodeList<SettingsDown>()
            Period.set(ctx, st.firstOrNull()?.monthStartDay ?: 1)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 설정 테이블이 없거나 조회에 실패하면 기존 값을 유지
        }

        prefs.setLastPull(uid, maxOf(sinceMs, maxMs - OVERLAP_MS))
        return count
    }
}