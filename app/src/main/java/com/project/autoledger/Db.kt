package com.project.autoledger

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.util.UUID

// ───────── 거래 내역 ─────────
@Entity(tableName = "tx", indices = [Index(value = ["dedupeHash"], unique = true)])
data class TxEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val amount: Long,
    val type: String,                 // expense / income
    val merchant: String,
    val cardName: String,
    val occurredAt: Long,             // epoch millis
    val dedupeHash: String,
    val synced: Boolean = false,      // false면 서버에 올릴 변경이 남아 있음
    val onServer: Boolean = false,    // 서버에 한 번이라도 올라간 내역인지
    val deleted: Boolean = false,
    val categoryId: String? = null,
    val memo: String = "",
    val tags: String = "",            // 쉼표로 구분
    val source: String = "notification",
    val editedAt: Long = System.currentTimeMillis()
)

@Dao
interface TxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)   // 같은 결제가 두 번 오면 무시
    suspend fun insert(tx: TxEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tx: TxEntity)

    @Query("SELECT * FROM tx WHERE id = :id")
    suspend fun get(id: String): TxEntity?

    @Query("SELECT * FROM tx WHERE deleted = 0 AND occurredAt >= :from AND occurredAt < :to ORDER BY occurredAt DESC")
    fun observeBetween(from: Long, to: Long): Flow<List<TxEntity>>

    @Query("SELECT * FROM tx WHERE synced = 0 ORDER BY editedAt LIMIT 200")
    suspend fun pending(): List<TxEntity>

    // 올리는 동안 다시 수정됐다면(editedAt이 달라졌다면) 표시하지 않음
    @Query("UPDATE tx SET synced = 1, onServer = 1 WHERE id = :id AND editedAt = :editedAt")
    suspend fun markSynced(id: String, editedAt: Long)

    @Query("UPDATE tx SET deleted = :deleted, synced = 0, editedAt = :now WHERE id = :id")
    suspend fun setDeleted(id: String, deleted: Boolean, now: Long)

    @Query("SELECT COUNT(*) FROM tx WHERE synced = 0")
    fun unsyncedCount(): Flow<Int>

    @Query("DELETE FROM tx")
    suspend fun deleteAll()

    @Query("SELECT * FROM tx WHERE deleted = 0 AND occurredAt >= :from AND occurredAt < :to")
    suspend fun between(from: Long, to: Long): List<TxEntity>

    @Query("UPDATE tx SET categoryId = :cat, synced = 0, editedAt = :now WHERE id IN (:ids)")
    suspend fun setCategory(ids: List<String>, cat: String?, now: Long)

    @Query("UPDATE tx SET deleted = :deleted, synced = 0, editedAt = :now WHERE id IN (:ids)")
    suspend fun setDeletedMany(ids: List<String>, deleted: Boolean, now: Long)

    @Query("UPDATE tx SET type = :type, categoryId = CASE WHEN :type = 'transfer' THEN NULL ELSE categoryId END, synced = 0, editedAt = :now WHERE id IN (:ids)")
    suspend fun setType(ids: List<String>, type: String, now: Long)

    @Query(
        "SELECT * FROM tx WHERE deleted = 0 AND (:kw = '' OR merchant LIKE '%' || :kw || '%' " +
                "OR memo LIKE '%' || :kw || '%' OR tags LIKE '%' || :kw || '%') " +
                "ORDER BY occurredAt DESC LIMIT 300"
    )
    fun searchAll(kw: String): Flow<List<TxEntity>>

    @Query(
        "SELECT * FROM tx WHERE deleted = 0 AND occurredAt >= :from AND occurredAt < :to " +
                "AND amount >= :min AND amount <= :max " +
                "AND (:kw = '' OR merchant LIKE '%' || :kw || '%' OR memo LIKE '%' || :kw || '%' " +
                "OR tags LIKE '%' || :kw || '%') ORDER BY occurredAt DESC LIMIT 500"
    )
    fun searchAdv(kw: String, from: Long, to: Long, min: Long, max: Long): Flow<List<TxEntity>>
}

// ───────── 카테고리 / 예산 (서버에서 내려받아 보관) ─────────
@Entity(tableName = "cat")
data class CatEntity(
    @PrimaryKey val id: String,
    val name: String,
    val color: String?,
    val kind: String = "expense"
)

@Dao
interface CatDao {
    @Query("SELECT * FROM cat ORDER BY rowid")
    fun all(): Flow<List<CatEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(list: List<CatEntity>)

    @Query("DELETE FROM cat")
    suspend fun deleteAll()

    @Query("SELECT * FROM cat")
    suspend fun list(): List<CatEntity>
}

@Entity(tableName = "budget")
data class BudgetEntity(
    @PrimaryKey @ColumnInfo(name = "bkey") val key: String,   // 'total' 또는 카테고리 id
    val amount: Long
)

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budget")
    fun all(): Flow<List<BudgetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(list: List<BudgetEntity>)

    @Query("DELETE FROM budget")
    suspend fun deleteAll()

    @Query("SELECT * FROM budget")
    suspend fun list(): List<BudgetEntity>

    @Query("DELETE FROM budget WHERE bkey = :key")
    suspend fun delete(key: String)
}

@Entity(tableName = "fav")
data class FavEntity(
    @PrimaryKey val id: String,
    val merchant: String,
    val amount: Long,
    val type: String,
    val categoryId: String?
)

@Dao
interface FavDao {
    @Query("SELECT * FROM fav ORDER BY rowid")
    fun all(): Flow<List<FavEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(list: List<FavEntity>)

    @Query("DELETE FROM fav")
    suspend fun deleteAll()
    @Query("SELECT * FROM fav ORDER BY rowid")
    suspend fun list(): List<FavEntity>

    @Query("SELECT * FROM fav WHERE id = :id")
    suspend fun get(id: String): FavEntity?
}

@Entity(tableName = "inbox")
data class InboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val text: String,
    val tab: String?,
    val at: Long,
    val seen: Boolean = false
)

@Dao
interface InboxDao {
    @Insert
    suspend fun insert(i: InboxEntity)

    @Query("SELECT * FROM inbox ORDER BY at DESC LIMIT 100")
    fun all(): Flow<List<InboxEntity>>

    @Query("SELECT COUNT(*) FROM inbox WHERE seen = 0")
    fun unread(): Flow<Int>

    @Query("UPDATE inbox SET seen = 1 WHERE seen = 0")
    suspend fun markAllRead()

    @Query("DELETE FROM inbox WHERE at < :before")
    suspend fun deleteBefore(before: Long)

    @Query("DELETE FROM inbox")
    suspend fun deleteAll()
}

// ───────── 수집 기록 (폰 안에서만, 마스킹된 문구) ─────────
@Entity(tableName = "capture", indices = [Index(value = ["receivedAt"])])
data class CaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pkg: String,
    val title: String?,
    val text: String?,
    val status: String,        // saved / saved_check / duplicate / canceled / no_match
    val receivedAt: Long
)

@Dao
interface CaptureDao {
    @Insert
    suspend fun insert(c: CaptureEntity)

    @Query("SELECT * FROM capture ORDER BY receivedAt DESC LIMIT 200")
    fun recent(): Flow<List<CaptureEntity>>

    @Query("DELETE FROM capture WHERE receivedAt < :before")
    suspend fun deleteBefore(before: Long)

    @Query("DELETE FROM capture")
    suspend fun deleteAll()
}

// ───────── 후보 앱 (패키지명과 횟수만, 알림 내용은 저장 안 함) ─────────
object CandidateState {
    const val NEW = 0
    const val ADDED = 1
    const val IGNORED = 2
}

@Entity(tableName = "candidate")
data class CandidateEntity(
    @PrimaryKey val pkg: String,
    val hitCount: Int,
    val lastAt: Long,
    val state: Int
)

@Dao
interface CandidateDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(c: CandidateEntity)

    @Query("UPDATE candidate SET hitCount = hitCount + 1, lastAt = :now WHERE pkg = :pkg")
    suspend fun touch(pkg: String, now: Long)

    @Query("SELECT * FROM candidate WHERE pkg = :pkg")
    suspend fun get(pkg: String): CandidateEntity?

    @Query("SELECT * FROM candidate WHERE state = 0 ORDER BY lastAt DESC")
    fun pending(): Flow<List<CandidateEntity>>

    @Query("SELECT * FROM candidate WHERE state = 1 ORDER BY pkg")
    fun added(): Flow<List<CandidateEntity>>

    @Query("UPDATE candidate SET state = :state WHERE pkg = :pkg")
    suspend fun setState(pkg: String, state: Int)

    @Query("DELETE FROM candidate WHERE pkg = :pkg")
    suspend fun remove(pkg: String)
}

// ───────── 데이터베이스 ─────────
private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `capture` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`pkg` TEXT NOT NULL, `title` TEXT, `text` TEXT, " +
                    "`status` TEXT NOT NULL, `receivedAt` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_capture_receivedAt` ON `capture` (`receivedAt`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `candidate` (" +
                    "`pkg` TEXT NOT NULL, `hitCount` INTEGER NOT NULL, " +
                    "`lastAt` INTEGER NOT NULL, `state` INTEGER NOT NULL, PRIMARY KEY(`pkg`))"
        )
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `tx` ADD COLUMN `onServer` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE `tx` SET `onServer` = `synced`")   // 이미 올라간 내역은 서버에 있는 것으로 표시
        db.execSQL("ALTER TABLE `tx` ADD COLUMN `deleted` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `tx` ADD COLUMN `categoryId` TEXT")
        db.execSQL("ALTER TABLE `tx` ADD COLUMN `memo` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `tx` ADD COLUMN `tags` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `tx` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'notification'")
        db.execSQL("ALTER TABLE `tx` ADD COLUMN `editedAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `cat` (" +
                    "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `color` TEXT, PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `budget` (" +
                    "`bkey` TEXT NOT NULL, `amount` INTEGER NOT NULL, PRIMARY KEY(`bkey`))"
        )
    }
}

private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `cat` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'expense'")
    }
}

private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `fav` (" +
                    "`id` TEXT NOT NULL, `merchant` TEXT NOT NULL, `amount` INTEGER NOT NULL, " +
                    "`type` TEXT NOT NULL, `categoryId` TEXT, PRIMARY KEY(`id`))"
        )
    }
}

private val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `inbox` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                    "`text` TEXT NOT NULL, `tab` TEXT, `at` INTEGER NOT NULL, `seen` INTEGER NOT NULL)"
        )
    }
}

@Database(
    entities = [
        TxEntity::class, CaptureEntity::class, CandidateEntity::class,
        CatEntity::class, BudgetEntity::class, FavEntity::class, InboxEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppDb : RoomDatabase() {
    abstract fun txDao(): TxDao
    abstract fun captureDao(): CaptureDao
    abstract fun candidateDao(): CandidateDao
    abstract fun catDao(): CatDao
    abstract fun budgetDao(): BudgetDao
    abstract fun favDao(): FavDao
    abstract fun inboxDao(): InboxDao

    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(ctx: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "ledger.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build().also { inst = it }
        }
    }
}