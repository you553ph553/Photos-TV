package com.photocast.phone

import android.app.Application
import com.photocast.shared.PhotoCastCacheManager

class PhotoCastPhoneApp : Application() {

  lateinit var cacheManager: PhotoCastCacheManager
    private set

  override fun onCreate() {
    super.onCreate()
    cacheManager = PhotoCastCacheManager(this)
    // Purge immédiate au démarrage au cas où l'application aurait été tuée par Android.
    cacheManager.purgeAll()
  }
}
