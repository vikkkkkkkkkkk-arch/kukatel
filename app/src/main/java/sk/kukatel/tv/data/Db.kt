package sk.kukatel.tv.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** key = "<type>:<tmdbId>:<season>:<episode>"; movies use season 0, episode 0. */
@Entity(tableName = "watched")
data class Watched(@PrimaryKey val key: String, val at: Long)

fun watchedKey(type: String, id: Int, season: Int, episode: Int) = "$type:$id:$season:$episode"

@Dao
interface WatchedDao {
    /** [prefix] is "<type>:<id>:", which cannot collide with another id. */
    @Query("SELECT `key` FROM watched WHERE `key` LIKE :prefix || '%'")
    fun keys(prefix: String): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(w: Watched)

    @Query("DELETE FROM watched WHERE `key` = :key")
    suspend fun remove(key: String)

    @Query("DELETE FROM watched")
    suspend fun clear()
}

/** A user-added Stremio addon. [manifestJson] is the manifest as fetched when it was added. */
@Entity(tableName = "modules")
data class Module(
    @PrimaryKey val manifestUrl: String,
    val name: String,
    val enabled: Boolean,
    val position: Int,
    val manifestJson: String,
) {
    /** Base URL that resource paths ("/catalog/...") are appended to. */
    val base: String get() = manifestUrl.removeSuffix("/manifest.json")
}

@Dao
interface ModuleDao {
    @Query("SELECT * FROM modules ORDER BY position")
    fun all(): Flow<List<Module>>

    @Query("SELECT * FROM modules WHERE manifestUrl = :url")
    suspend fun get(url: String): Module?

    @Query("SELECT MAX(position) FROM modules")
    suspend fun maxPosition(): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(m: Module)

    @Update
    suspend fun update(modules: List<Module>)

    @Query("DELETE FROM modules WHERE manifestUrl = :url")
    suspend fun delete(url: String)
}

/** Playback position of one movie/episode; [key] is the same as [Watched.key]. */
@Entity(tableName = "progress")
data class Progress(
    @PrimaryKey val key: String,
    val type: String,
    val tmdbId: Int,
    val season: Int,
    val episode: Int,
    val title: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
) {
    /** Treated as finished (and marked watched) from 92% on, so credits do not keep a title in "Continue watching". */
    val finished: Boolean get() = durationMs > 0 && positionMs * 100 >= durationMs * 92
}

@Dao
interface ProgressDao {
    @Query("SELECT * FROM progress WHERE `key` = :key")
    suspend fun get(key: String): Progress?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(p: Progress)

    @Query("DELETE FROM progress")
    suspend fun clear()

    @Query("SELECT * FROM progress WHERE positionMs > 0 AND (durationMs <= 0 OR positionMs * 100 < durationMs * 92) ORDER BY updatedAt DESC LIMIT 40")
    fun unfinished(): Flow<List<Progress>>
}

/**
 * A title the user follows. [lastEpisode] = season * 10000 + episode of the newest aired episode seen so far
 * (0 for movies), so the background check only notifies about what is newer.
 */
@Entity(tableName = "watchlist")
data class WatchItem(
    @PrimaryKey val key: String,
    val type: String,
    val tmdbId: Int,
    val title: String,
    val posterUrl: String?,
    val imdbId: String?,
    val addedAt: Long,
    val lastEpisode: Int,
    val sourceNotified: Boolean,
)

@Dao
interface WatchlistDao {
    @Query("SELECT * FROM watchlist ORDER BY addedAt DESC")
    fun all(): Flow<List<WatchItem>>

    @Query("SELECT * FROM watchlist")
    suspend fun snapshot(): List<WatchItem>

    @Query("SELECT COUNT(*) > 0 FROM watchlist WHERE `key` = :key")
    fun contains(key: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WatchItem)

    @Query("DELETE FROM watchlist WHERE `key` = :key")
    suspend fun delete(key: String)
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `watchlist` (`key` TEXT NOT NULL, `type` TEXT NOT NULL, `tmdbId` INTEGER NOT NULL, " +
                "`title` TEXT NOT NULL, `posterUrl` TEXT, `imdbId` TEXT, `addedAt` INTEGER NOT NULL, " +
                "`lastEpisode` INTEGER NOT NULL, `sourceNotified` INTEGER NOT NULL, PRIMARY KEY(`key`))"
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `progress` (`key` TEXT NOT NULL, `type` TEXT NOT NULL, `tmdbId` INTEGER NOT NULL, " +
                "`season` INTEGER NOT NULL, `episode` INTEGER NOT NULL, `title` TEXT NOT NULL, `posterUrl` TEXT, " +
                "`backdropUrl` TEXT, `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))"
        )
    }
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `modules` (`manifestUrl` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`enabled` INTEGER NOT NULL, `position` INTEGER NOT NULL, `manifestJson` TEXT NOT NULL, " +
                "PRIMARY KEY(`manifestUrl`))"
        )
    }
}

// Later stages add tables (watchlist, history, playback position) with further migrations.
@Database(entities = [Watched::class, Module::class, Progress::class, WatchItem::class], version = 4, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun watchlist(): WatchlistDao
    abstract fun watched(): WatchedDao
    abstract fun modules(): ModuleDao
    abstract fun progress(): ProgressDao
}
