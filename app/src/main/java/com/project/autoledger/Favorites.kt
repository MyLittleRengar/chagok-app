package com.project.autoledger

import android.content.Context
import androidx.room.withTransaction
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FavDown(
    val id: String,
    val merchant: String,
    val amount: Long,
    val type: String,
    @SerialName("category_id") val categoryId: String? = null
)

@Serializable
data class FavUp(
    val merchant: String,
    val amount: Long,
    val type: String,
    @SerialName("category_id") val categoryId: String?
)

object Favs {
    /** 서버의 즐겨찾기를 내려받아 폰에 저장 (실패해도 기존 목록을 유지) */
    suspend fun refresh(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val rows = Supa.client.from("favorites")
                .select(Columns.list("id", "merchant", "amount", "type", "category_id")) {
                    order("created_at", Order.ASCENDING)
                }.decodeList<FavDown>()
            val db = AppDb.get(ctx)
            db.withTransaction {
                db.favDao().deleteAll()
                db.favDao().insertAll(rows.map { FavEntity(it.id, it.merchant, it.amount, it.type, it.categoryId) })
            }
            runCatching { WidgetUpdater.refresh(ctx) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** 성공하면 null, 실패하면 안내 문구 */
    suspend fun add(ctx: Context, merchant: String, amount: Long, type: String, categoryId: String?): String? =
        withContext(Dispatchers.IO) {
            try {
                Supa.client.from("favorites").insert(FavUp(merchant, amount, type, categoryId))
                refresh(ctx)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val m = e.message ?: ""
                if (m.contains("23505") || m.contains("duplicate", ignoreCase = true)) "이미 즐겨찾기에 있어요"
                else "저장하지 못했어요. 인터넷 연결을 확인해 주세요"
            }
        }

    suspend fun remove(ctx: Context, id: String): Boolean = withContext(Dispatchers.IO) {
        try {
            Supa.client.from("favorites").delete { filter { eq("id", id) } }
            refresh(ctx)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }
}