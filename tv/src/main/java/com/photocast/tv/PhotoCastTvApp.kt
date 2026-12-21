package com.photocast.tv

import android.app.Application
import com.photocast.shared.PhotoCastCacheManager

class PhotoCastTvApp : Application() {

  lateinit var cacheManager: PhotoCastCacheManager
    private set

  override fun onCreate() {
    super.onCreate()
    cacheManager = PhotoCastCacheManager(this)
    // Purge immédiate au démarrage au cas où l'application aurait été tuée par le système.
    cacheManager.purgeAll()
  }
}
