package com.photocast.shared

import android.content.Context
import java.io.File

/**
 * Gestionnaire du dossier temporaire dédié sous `cacheDir/photocast_tmp`.
 *
 * Règles obligatoires :
 * - Tous les fichiers temporaires (miniatures, photos converties, segments vidéo,
 *   musique) doivent être écrits dans [cacheDirectory].
 * - Purge immédiate à chaque démarrage (si l'app a été tuée par le système),
 *   à la déconnexion, à l'arrêt du partage et à la fermeture (ou mise en
 *   arrière-plan sur TV).
 * - Ne touche jamais aux médias originaux stockés dans MediaStore.
 */
class PhotoCastCacheManager(private val baseCacheDir: File) {

  constructor(context: Context) : this(context.cacheDir)

  val cacheDirectory: File
    get() = File(baseCacheDir, PhotoCastConstants.TEMP_CACHE_DIR_NAME)

  @Synchronized
  fun ensureDirectory(): File {
    val dir = cacheDirectory
    if (!dir.exists()) {
      dir.mkdirs()
    }
    return dir
  }

  @Synchronized
  fun createTempSubdir(name: String): File {
    require(name.isNotBlank() && !name.contains("..") && !name.contains(File.separatorChar)) {
      "Nom de sous-dossier temporaire invalide : $name"
    }
    val sub = File(ensureDirectory(), name)
    if (!sub.exists()) {
      sub.mkdirs()
    }
    return sub
  }

  @Synchronized
  fun purgeAll(): Boolean {
    val dir = cacheDirectory
    if (!dir.exists()) {
      return true
    }
    val deleted = dir.deleteRecursively()
    val existsAfter = dir.exists()
    return deleted && !existsAfter
  }

  @Synchronized
  fun isEmpty(): Boolean {
    val dir = cacheDirectory
    if (!dir.exists()) return true
    return dir.listFiles()?.isEmpty() ?: true
  }

  @Synchronized
  fun sizeBytes(): Long {
    val dir = cacheDirectory
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
  }
}
