package com.photocast.tv

import android.app.Application
import android.content.ComponentCallbacks2
import com.photocast.shared.PhotoCastCacheManager
import com.photocast.shared.diag.PhotoCastLog

class PhotoCastTvApp : Application() {

  lateinit var cacheManager: PhotoCastCacheManager
    private set

  @Volatile
  private var onTrimMemoryAction: (() -> Unit)? = null

  override fun onCreate() {
    super.onCreate()
    TvCrashReporter.install(this)
    cacheManager = PhotoCastCacheManager(this)
    // Purge immédiate au démarrage au cas où l'application aurait été tuée par le système.
    cacheManager.purgeAll()
  }

  fun setMemoryTrimHandler(handler: (() -> Unit)?) {
    onTrimMemoryAction = handler
  }

  @Suppress("DEPRECATION")
  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
      level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
    ) {
      PhotoCastLog.warn("Mémoire TV", "Alerte mémoire système (niveau $level) — purge des caches RAM.")
      onTrimMemoryAction?.invoke()
    }
  }

  override fun onLowMemory() {
    super.onLowMemory()
    PhotoCastLog.warn("Mémoire TV", "Mémoire TV faible — libération des caches RAM.")
    onTrimMemoryAction?.invoke()
  }
}
