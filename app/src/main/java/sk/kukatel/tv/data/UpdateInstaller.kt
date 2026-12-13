package sk.kukatel.tv.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import sk.kukatel.tv.BuildConfig
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads the APK of a release and hands it to the system installer, which asks the user once more and refuses
 * a file that is not signed with the same key as the installed app.
 */
@Singleton
class UpdateInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    /** False on any failure. [progress] gets 0..100. */
    suspend fun installFrom(url: String, progress: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://github.com/${BuildConfig.GITHUB_REPO}/releases/download/")) return@withContext false
        runCatching {
            val file = File(context.cacheDir, "updates").apply { mkdirs() }.resolve("kukatel.apk")
            // The shared client gives up after 20 s, far too short for a whole APK.
            val patient = client.newBuilder().callTimeout(15, TimeUnit.MINUTES).build()
            patient.newCall(Request.Builder().url(url).header("User-Agent", "KUKATEL").build()).execute().use { r ->
                check(r.isSuccessful) { "HTTP ${r.code}" }
                val body = checkNotNull(r.body)
                val total = body.contentLength()
                body.byteStream().use { input ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            if (total > 0) progress((done * 100 / total).toInt())
                        }
                        check(total <= 0 || done == total) { "incomplete download" }
                    }
                }
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
    }
}
