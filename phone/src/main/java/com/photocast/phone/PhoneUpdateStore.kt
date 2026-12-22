package com.photocast.phone

import android.content.Context
import com.photocast.shared.update.GitHubReleaseUpdater

/**
 * Stockage local minimal des préférences de vérification des mises à jour GitHub Releases.
 * Aucun secret ni jeton n'est enregistré.
 */
class PhoneUpdateStore(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun getRepoSlug(): String {
    val saved = prefs.getString(KEY_REPO, null)?.trim().orEmpty()
    if (saved.isNotEmpty()) return saved
    return BuildConfig.GITHUB_REPO.trim()
  }

  fun setRepoSlug(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
      prefs.edit().remove(KEY_REPO).apply()
      return ""
    }
    val normalized = GitHubReleaseUpdater.normalizeRepoSlug(trimmed) ?: return null
    prefs.edit().putString(KEY_REPO, normalized).apply()
    return normalized
  }

  fun isIncludePrereleases(): Boolean = prefs.getBoolean(KEY_PRERELEASE, false)

  fun setIncludePrereleases(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_PRERELEASE, enabled).apply()
  }

  companion object {
    private const val PREFS_NAME = "photocast_phone_update"
    private const val KEY_REPO = "github_repo"
    private const val KEY_PRERELEASE = "include_prereleases"
  }
}
