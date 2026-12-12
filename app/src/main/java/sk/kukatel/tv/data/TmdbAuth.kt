package sk.kukatel.tv.data

import kotlinx.coroutines.CancellationException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class TokenState { Idle, Checking, Invalid, NetworkError, Ok }

/** Verifies a TMDB read-access token against TMDB and stores it only if TMDB accepts it. */
@Singleton
class TmdbAuth @Inject constructor(private val api: TmdbApi, private val store: SettingsStore) {
    suspend fun verifyAndSave(raw: String): TokenState {
        val t = raw.trim()
        if (t.isEmpty()) return TokenState.Invalid
        return try {
            if (api.configuration("Bearer $t").isSuccessful) {
                store.setToken(t)
                TokenState.Ok
            } else TokenState.Invalid
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            TokenState.NetworkError
        }
    }
}
