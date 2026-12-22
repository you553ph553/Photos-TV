package com.photocast.tv

import android.content.Context

data class SavedTvPosition(
  val sectionName: String = TvNavSection.HOME.name,
  val albumKey: String? = null,
  val lastMediaId: Long = 0L,
)

/**
 * Mémorise localement la dernière position de navigation (section, album, photo)
 * afin de reprendre au même endroit après un redémarrage de l'app TV, sans reboucler.
 * Aucun jeton ni donnée sensible n'est stocké.
 */
class TvPlaybackPositionStore(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun save(section: TvNavSection, albumKey: String?, lastMediaId: Long?) {
    prefs.edit()
      .putString(KEY_SECTION, section.name)
      .putString(KEY_ALBUM_KEY, albumKey)
      .putLong(KEY_MEDIA_ID, lastMediaId ?: 0L)
      .apply()
  }

  fun load(): SavedTvPosition = SavedTvPosition(
    sectionName = prefs.getString(KEY_SECTION, TvNavSection.HOME.name) ?: TvNavSection.HOME.name,
    albumKey = prefs.getString(KEY_ALBUM_KEY, null)?.takeIf { it.isNotBlank() },
    lastMediaId = prefs.getLong(KEY_MEDIA_ID, 0L),
  )

  fun clear() {
    prefs.edit().clear().apply()
  }

  companion object {
    private const val PREFS_NAME = "photocast_tv_position"
    private const val KEY_SECTION = "section"
    private const val KEY_ALBUM_KEY = "album_key"
    private const val KEY_MEDIA_ID = "media_id"
  }
}
