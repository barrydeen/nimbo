package app.nimbo.backup.data

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import app.nimbo.backup.data.api.NimboClient
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import java.io.File

/**
 * Factory helpers for authenticated media loading (Coil 3) and range-based
 * audio/video streaming (AndroidX Media3) backed by [NimboClient]'s OkHttp
 * clients, plus FileProvider cache paths for Share / Open With.
 */
object MediaClients {

    const val IMAGE_CACHE_DIR: String = "image_cache"
    const val IMAGE_DISK_CACHE_BYTES: Long = 150L * 1024L * 1024L
    const val SHARED_FILES_DIR: String = "shared"

    /**
     * Builds a Coil 3 [ImageLoader] wired to [NimboClient.authenticatedHttpClient]
     * with an in-memory cache (25% of app memory) and a 150 MiB disk cache under
     * `cacheDir/image_cache`.
     */
    fun createImageLoader(
        context: Context,
        client: NimboClient,
    ): ImageLoader {
        val appContext = context.applicationContext
        return ImageLoader.Builder(appContext)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { client.authenticatedHttpClient() },
                    ),
                )
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(appContext, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(appContext.cacheDir, IMAGE_CACHE_DIR))
                    .maxSizeBytes(IMAGE_DISK_CACHE_BYTES)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    /**
     * Builds a Media3 [OkHttpDataSource.Factory] wired to
     * [NimboClient.mediaStreamHttpClient] (`Authorization: Bearer` +
     * `Accept-Encoding: identity` for clean RFC 7233 range streaming).
     */
    @OptIn(UnstableApi::class)
    fun createMediaDataSourceFactory(client: NimboClient): OkHttpDataSource.Factory =
        OkHttpDataSource.Factory(client.mediaStreamHttpClient())

    /** Directory exposed by `FileProvider` (`cache-path path="shared/"`). */
    fun sharedFilesDir(context: Context): File =
        File(context.applicationContext.cacheDir, SHARED_FILES_DIR).apply { mkdirs() }

    /** `FileProvider` authority matching `AndroidManifest.xml`. */
    fun fileProviderAuthority(context: Context): String =
        "${context.applicationContext.packageName}.fileprovider"
}
