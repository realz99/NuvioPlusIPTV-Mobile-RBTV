package com.nuvio.app

import android.app.Application
import android.content.Context
import android.os.Build
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.nuvio.app.core.network.NetworkErrorInterceptor
import com.nuvio.app.core.diagnostics.LocalCrashReports
import com.nuvio.app.core.poster.CustomPosterFallbackInterceptor
import com.nuvio.app.core.ui.imageConnectivityChecker
import com.nuvio.app.features.player.LibassWorkerPolicy
import com.nuvio.app.features.servers.plex.PlexArtworkInterceptor
import com.nuvio.app.features.servers.silo.SiloArtworkInterceptor
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp

/**
 * Custom Application class that implements [SingletonImageLoader.Factory] to guarantee
 * the Coil ImageLoader (with [CustomPosterFallbackInterceptor]) is created before any
 * image request. Without this, Coil's auto-init ContentProvider creates the singleton
 * before MainActivity.onCreate, and interceptors registered later are ignored.
 */
class NuvioApplication : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        val process = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName() else {
            val manager = getSystemService(android.app.ActivityManager::class.java)
            manager?.runningAppProcesses?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        }
        // Only the WireGuard service runs in this process; the app itself starts nothing there.
        if (process == "$packageName:wireguard_sdk") return
        LocalCrashReports.install(this)
        com.nuvio.app.core.network.AdBlock.start()
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        LibassWorkerPolicy.apply(base)
    }

    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .crossfade(true)
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .components {
                add(CustomPosterFallbackInterceptor())
                add(PlexArtworkInterceptor())
                add(SiloArtworkInterceptor())
                add(SvgDecoder.Factory())
                add(
                    KtorNetworkFetcherFactory(
                        httpClient = {
                            HttpClient(OkHttp) {
                                engine {
                                    // Live TV fork: pictures asked for in the app's name. Some sites (Wikimedia, where
                                    // many playlists and guides take channel logos) answer 403 to OkHttp's own user agent.
                                    addInterceptor { chain ->
                                        val request = chain.request()
                                        if (request.header("User-Agent") != null && !request.header("User-Agent")!!.startsWith("okhttp")) chain.proceed(request)
                                        else chain.proceed(request.newBuilder().header("User-Agent", "Nuvio/${com.nuvio.app.core.build.AppVersionConfig.VERSION_NAME.ifBlank { "dev" }}").build())
                                    }
                                    addInterceptor(NetworkErrorInterceptor())
                                }
                            }
                        },
                        cacheStrategy = { CacheControlCacheStrategy() },
                        connectivityChecker = ::imageConnectivityChecker,
                    ),
                )
                if (Build.VERSION.SDK_INT >= 28) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
    }
}
