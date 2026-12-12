package sk.kukatel.tv

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import dagger.hilt.android.HiltAndroidApp
import sk.kukatel.tv.data.WatchlistWorker

@HiltAndroidApp
class KukatelApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        WatchlistWorker.schedule(this)
    }

    /** Conservative caches: cheap TV boxes have little RAM and slow storage. Posters are decoded at their on-screen size. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.15).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(150L * 1024 * 1024).build() }
        .crossfade(false)
        .build()
}
