package com.appsentinel.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** One DNS lookup seen by the local VPN, attributed to the app that made it. */
@Entity(tableName = "dns_events", indices = [Index("ts"), Index("pkg")])
data class DnsEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val uid: Int,
    val pkg: String,
    val domain: String,
    val qtype: Int,
    /** App was not on screen (or the screen was off) when it made the lookup. */
    val background: Boolean,
    val screenOff: Boolean,
    /** Tracker company name if the domain is a known tracker/ad endpoint. */
    val tracker: String?,
    val blocked: Boolean,
)

/** A change in shared storage. [ownerPkg] is only known for MediaStore items (the app that created the file). */
@Entity(tableName = "file_events", indices = [Index("ts"), Index("ownerPkg")])
data class FileEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val kind: String,
    val path: String,
    val ownerPkg: String?,
    val source: String,
    val screenOff: Boolean,
    /** App that was on screen at the time; context only, not proof of who touched the file. */
    val foregroundPkg: String?,
)

@Entity(tableName = "alerts", indices = [Index("ts")])
data class AlertEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val pkg: String?,
    val severity: Int,
    val title: String,
    val message: String,
)

data class DnsAppStats(
    val pkg: String,
    val total: Int,
    val bg: Int,
    val screenOff: Int,
    val trackerHits: Int,
    val trackers: Int,
    val blocked: Int,
    val domains: Int,
)

data class DomainCount(
    val domain: String,
    val total: Int,
    val bg: Int,
    val tracker: String?,
    val blocked: Int,
    val lastTs: Long,
)

data class DnsTick(val ts: Long, val background: Boolean, val blocked: Boolean)

data class FileTick(val ts: Long, val screenOff: Boolean)

data class OwnerCount(val pkg: String, val n: Int)

@Dao
interface DnsDao {
    @Insert
    suspend fun insertAll(events: List<DnsEvent>)

    @Query("SELECT * FROM dns_events ORDER BY ts DESC LIMIT :limit")
    fun latest(limit: Int): Flow<List<DnsEvent>>

    @Query(
        """SELECT pkg, COUNT(*) AS total, SUM(background) AS bg, SUM(screenOff) AS screenOff,
           SUM(CASE WHEN tracker IS NOT NULL THEN 1 ELSE 0 END) AS trackerHits,
           COUNT(DISTINCT tracker) AS trackers, SUM(blocked) AS blocked,
           COUNT(DISTINCT domain) AS domains
           FROM dns_events WHERE ts >= :since GROUP BY pkg"""
    )
    suspend fun statsSince(since: Long): List<DnsAppStats>

    @Query(
        """SELECT domain, COUNT(*) AS total, SUM(background) AS bg, MAX(tracker) AS tracker,
           SUM(blocked) AS blocked, MAX(ts) AS lastTs
           FROM dns_events WHERE pkg = :pkg AND ts >= :since
           GROUP BY domain ORDER BY total DESC LIMIT 150"""
    )
    suspend fun domainsFor(pkg: String, since: Long): List<DomainCount>

    @Query("SELECT ts, background, blocked FROM dns_events WHERE pkg = :pkg AND ts >= :since ORDER BY ts")
    suspend fun ticksFor(pkg: String, since: Long): List<DnsTick>

    @Query("SELECT ts, background, blocked FROM dns_events WHERE ts >= :since ORDER BY ts")
    fun ticksSince(since: Long): Flow<List<DnsTick>>

    @Query("DELETE FROM dns_events WHERE ts < :before")
    suspend fun prune(before: Long)
}

@Dao
interface FileDao {
    @Insert
    suspend fun insertAll(events: List<FileEvent>)

    @Query("SELECT * FROM file_events ORDER BY ts DESC LIMIT :limit")
    fun latest(limit: Int): Flow<List<FileEvent>>

    @Query("SELECT ts, screenOff FROM file_events WHERE ts >= :since ORDER BY ts")
    fun ticksSince(since: Long): Flow<List<FileTick>>

    @Query("SELECT ownerPkg AS pkg, COUNT(*) AS n FROM file_events WHERE ts >= :since AND ownerPkg IS NOT NULL GROUP BY ownerPkg")
    suspend fun ownersSince(since: Long): List<OwnerCount>

    @Query("SELECT * FROM file_events WHERE ownerPkg = :pkg ORDER BY ts DESC LIMIT :limit")
    suspend fun forOwner(pkg: String, limit: Int): List<FileEvent>

    @Query("DELETE FROM file_events WHERE ts < :before")
    suspend fun prune(before: Long)
}

@Dao
interface AlertDao {
    @Insert
    suspend fun insert(alert: AlertEvent)

    @Query("SELECT * FROM alerts ORDER BY ts DESC LIMIT :limit")
    fun latest(limit: Int): Flow<List<AlertEvent>>

    @Query("DELETE FROM alerts WHERE ts < :before")
    suspend fun prune(before: Long)
}

@Database(
    entities = [DnsEvent::class, FileEvent::class, AlertEvent::class],
    version = 1,
    exportSchema = false,
)
abstract class SentinelDatabase : RoomDatabase() {
    abstract fun dns(): DnsDao
    abstract fun files(): FileDao
    abstract fun alerts(): AlertDao

    companion object {
        fun build(context: Context): SentinelDatabase =
            Room.databaseBuilder(context, SentinelDatabase::class.java, "sentinel.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
