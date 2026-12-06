package com.iptvapp.tv

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.iptvapp.tv.data.db.AppDatabase
import com.iptvapp.tv.data.settings.SettingsRepository
import com.iptvapp.tv.data.source.SourceImporter
import com.iptvapp.tv.data.user.UserDatabase
import com.iptvapp.tv.data.work.Refresh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Contenitore delle dipendenze dell'app (niente framework di DI: è piccola e deve avviarsi veloce). */
class IptvApp : Application(), SingletonImageLoader.Factory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
    val db: AppDatabase by lazy { AppDatabase.create(this) }
    val userDb: UserDatabase by lazy { UserDatabase.create(this) }
    val settings: SettingsRepository by lazy { SettingsRepository(this) }
    val importer: SourceImporter by lazy { SourceImporter(db, http, cacheDir) }

    override fun onCreate() {
        super.onCreate()
        // Ripianifica l'aggiornamento automatico ogni volta che cambia l'intervallo.
        appScope.launch {
            settings.settings.map { it.refreshHours }.distinctUntilChanged().collect { Refresh.schedulePeriodic(this@IptvApp, it) }
        }
        // All'avvio, se i dati sono più vecchi dell'intervallo, aggiorna subito in background.
        appScope.launch {
            val s = settings.current()
            val src = s.activeSource ?: return@launch
            val last = db.content().state(src.id)?.lastRefresh ?: 0L
            val maxAge = TimeUnit.HOURS.toMillis(s.refreshHours.coerceAtLeast(1).toLong())
            if (s.refreshHours > 0 && System.currentTimeMillis() - last > maxAge) Refresh.runNow(this@IptvApp)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(200L * 1024 * 1024).build() }
            .crossfade(false)
            .build()
}

val Context.app: IptvApp get() = applicationContext as IptvApp
