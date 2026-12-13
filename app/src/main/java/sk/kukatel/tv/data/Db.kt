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
@Entity(tableName = "watched", primaryKeys = ["profile", "key"])
data class Watched(val key: String, val at: Long, val profile: Int = 1)

fun watchedKey(type: String, id: Int, season: Int, episode: Int) = "$type:$id:$season:$episode"

/** The default user is profile 1 and has no row; [Profile] rows are the added ones. */
private const val ACTIVE = "COALESCE((SELECT id FROM profiles WHERE active = 1), 1)"

/** History, positions and the watchlist belong to a profile. The queries resolve it, so every flow follows a switch. */
interface ProfileScoped {
    @Query("SELECT $ACTIVE")
    suspend fun activeProfile(): Int
}

@Entity(tableName = "profiles")
data class Profile(@PrimaryKey val id: Int, val name: String, val active: Boolean = false)

@Dao
interface ProfileDao : ProfileScoped {
    @Query("SELECT * FROM profiles ORDER BY id")
    fun all(): Flow<List<Profile>>

    @Query("SELECT $ACTIVE")
    fun current(): Flow<Int>

    @Query("SELECT COALESCE(MAX(id), 1) + 1 FROM profiles")
    suspend fun nextId(): Int

    @Insert
    suspend fun insert(p: Profile)

    suspend fun add(name: String) = insert(Profile(nextId(), name))

    /** Id 1 matches no row, which leaves the default user active. */
    @Query("UPDATE profiles SET active = (id = :id)")
    suspend fun activate(id: Int)
}

@Dao
interface WatchedDao : ProfileScoped {
    /** [prefix] is "<type>:<id>:", which cannot collide with another id. */
    @Query("SELECT `key` FROM watched WHERE profile = $ACTIVE AND `key` LIKE :prefix || '%'")
    fun keys(prefix: String): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(w: Watched)

    suspend fun add(w: Watched) = insert(w.copy(profile = activeProfile()))

    @Query("DELETE FROM watched WHERE profile = $ACTIVE AND `key` = :key")
    suspend fun remove(key: String)

    @Query("DELETE FROM watched WHERE profile = $ACTIVE")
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
@Entity(tableName = "progress", primaryKeys = ["profile", "key"])
data class Progress(
    val key: String,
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
    val profile: Int = 1,
) {
    /** Treated as finished (and marked watched) from 92% on, so credits do not keep a title in "Continue watching". */
    val finished: Boolean get() = durationMs > 0 && positionMs * 100 >= durationMs * 92
}

@Dao
interface ProgressDao : ProfileScoped {
    @Query("SELECT * FROM progress WHERE profile = $ACTIVE AND `key` = :key")
    suspend fun get(key: String): Progress?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(p: Progress)

    suspend fun upsert(p: Progress) = insert(p.copy(profile = activeProfile()))

    @Query("DELETE FROM progress WHERE profile = $ACTIVE")
    suspend fun clear()

    @Query("DELETE FROM progress WHERE profile = $ACTIVE AND type = :type AND tmdbId = :tmdbId")
    suspend fun deleteTitle(type: String, tmdbId: Int)

    /** Newest first. */
    @Query("SELECT * FROM progress WHERE profile = $ACTIVE AND positionMs > 0 AND (durationMs <= 0 OR positionMs * 100 < durationMs * 92) ORDER BY updatedAt DESC LIMIT 40")
    fun unfinished(): Flow<List<Progress>>
}

/**
 * A title the user follows. [lastEpisode] = season * 10000 + episode of the newest aired episode seen so far
 * (0 for movies), so the background check only notifies about what is newer.
 */
@Entity(tableName = "watchlist", primaryKeys = ["profile", "key"])
data class WatchItem(
    val key: String,
    val type: String,
    val tmdbId: Int,
    val title: String,
    val posterUrl: String?,
    val imdbId: String?,
    val addedAt: Long,
    val lastEpisode: Int,
    val sourceNotified: Boolean,
    val profile: Int = 1,
)

@Dao
interface WatchlistDao : ProfileScoped {
    @Query("SELECT * FROM watchlist WHERE profile = $ACTIVE ORDER BY addedAt DESC")
    fun all(): Flow<List<WatchItem>>

    @Query("SELECT * FROM watchlist WHERE profile = $ACTIVE")
    suspend fun snapshot(): List<WatchItem>

    /** All users, for the background check. */
    @Query("SELECT * FROM watchlist")
    suspend fun everyone(): List<WatchItem>

    @Query("SELECT COUNT(*) > 0 FROM watchlist WHERE profile = $ACTIVE AND `key` = :key")
    fun contains(key: String): Flow<Boolean>

    /** Keeps [WatchItem.profile] as it is. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun update(item: WatchItem)

    suspend fun add(item: WatchItem) = update(item.copy(profile = activeProfile()))

    @Query("DELETE FROM watchlist WHERE profile = $ACTIVE AND `key` = :key")
    suspend fun delete(key: String)
}

/** Adds profiles: the three per-user tables are rebuilt with (profile, key) as primary key; existing rows go to user 1. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `profiles` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `active` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        fun rebuild(table: String, columns: String, definition: String) {
            db.execSQL("CREATE TABLE `${table}_new` ($definition, `profile` INTEGER NOT NULL, PRIMARY KEY(`profile`, `key`))")
            db.execSQL("INSERT INTO `${table}_new` ($columns, `profile`) SELECT $columns, 1 FROM `$table`")
            db.execSQL("DROP TABLE `$table`")
            db.execSQL("ALTER TABLE `${table}_new` RENAME TO `$table`")
        }
        rebuild("watched", "`key`, `at`", "`key` TEXT NOT NULL, `at` INTEGER NOT NULL")
        rebuild(
            "progress", "`key`, `type`, `tmdbId`, `season`, `episode`, `title`, `posterUrl`, `backdropUrl`, `positionMs`, `durationMs`, `updatedAt`",
            "`key` TEXT NOT NULL, `type` TEXT NOT NULL, `tmdbId` INTEGER NOT NULL, `season` INTEGER NOT NULL, `episode` INTEGER NOT NULL, " +
                "`title` TEXT NOT NULL, `posterUrl` TEXT, `backdropUrl` TEXT, `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL",
        )
        rebuild(
            "watchlist", "`key`, `type`, `tmdbId`, `title`, `posterUrl`, `imdbId`, `addedAt`, `lastEpisode`, `sourceNotified`",
            "`key` TEXT NOT NULL, `type` TEXT NOT NULL, `tmdbId` INTEGER NOT NULL, `title` TEXT NOT NULL, `posterUrl` TEXT, `imdbId` TEXT, " +
                "`addedAt` INTEGER NOT NULL, `lastEpisode` INTEGER NOT NULL, `sourceNotified` INTEGER NOT NULL",
        )
    }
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
@Database(entities = [Watched::class, Module::class, Progress::class, WatchItem::class, Profile::class], version = 5, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun watchlist(): WatchlistDao
    abstract fun watched(): WatchedDao
    abstract fun modules(): ModuleDao
    abstract fun progress(): ProgressDao
    abstract fun profiles(): ProfileDao
}
