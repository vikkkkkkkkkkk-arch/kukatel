package sk.kukatel.tv.di

import android.content.Context
import androidx.room.Room
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import sk.kukatel.tv.data.AppDb
import sk.kukatel.tv.data.MIGRATION_1_2
import sk.kukatel.tv.data.MIGRATION_2_3
import sk.kukatel.tv.data.MIGRATION_3_4
import sk.kukatel.tv.data.MIGRATION_4_5
import sk.kukatel.tv.data.ProfileDao
import sk.kukatel.tv.data.WatchlistDao
import sk.kukatel.tv.data.ProgressDao
import sk.kukatel.tv.data.ModuleApi
import sk.kukatel.tv.data.ModuleDao
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.data.TMDB_BASE
import sk.kukatel.tv.data.TMDB_HOST
import sk.kukatel.tv.data.TmdbApi
import sk.kukatel.tv.data.WatchedDao
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun json(): Json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Provides @Singleton
    fun db(@ApplicationContext ctx: Context): AppDb =
        Room.databaseBuilder(ctx, AppDb::class.java, "kukatel.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build()

    @Provides fun profileDao(db: AppDb): ProfileDao = db.profiles()
    @Provides fun watchlistDao(db: AppDb): WatchlistDao = db.watchlist()
    @Provides fun progressDao(db: AppDb): ProgressDao = db.progress()
    @Provides fun watchedDao(db: AppDb): WatchedDao = db.watched()
    @Provides fun moduleDao(db: AppDb): ModuleDao = db.modules()

    @Provides @Singleton
    fun okHttp(store: SettingsStore): OkHttpClient = OkHttpClient.Builder()
        // Slow or dead addons must not hang a screen.
        .callTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request()
            // Only ever send the TMDB token to TMDB, never to user-added module hosts.
            if (req.url.host != TMDB_HOST || req.header("Authorization") != null) {
                chain.proceed(req)
            } else {
                val token = runBlocking { store.token.first() }
                chain.proceed(
                    if (token.isNullOrBlank()) req
                    else req.newBuilder().header("Authorization", "Bearer $token").build()
                )
            }
        }
        .build()

    // The base URL only serves TMDB; module calls pass absolute URLs.
    @Provides @Singleton
    fun retrofit(client: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl(TMDB_BASE)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    @Provides @Singleton fun tmdb(retrofit: Retrofit): TmdbApi = retrofit.create(TmdbApi::class.java)
    @Provides @Singleton fun moduleApi(retrofit: Retrofit): ModuleApi = retrofit.create(ModuleApi::class.java)
}
