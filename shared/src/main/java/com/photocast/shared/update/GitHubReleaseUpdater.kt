package com.photocast.shared.update

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.photocast.shared.diag.PhotoCastLog
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class ReleaseAsset(
  val name: String,
  val downloadUrl: String,
  val sizeBytes: Long,
  val contentType: String = "",
  val sha256Digest: String? = null,
)

data class GitHubReleaseInfo(
  val tagName: String,
  val title: String,
  val body: String,
  val htmlUrl: String,
  val publishedAt: String,
  val isPrerelease: Boolean,
  val matchingApk: ReleaseAsset?,
  val allAssets: List<ReleaseAsset>,
)

sealed interface UpdateCheckResult {
  data class UpToDate(
    val currentVersion: String,
    val latestRelease: GitHubReleaseInfo,
  ) : UpdateCheckResult

  data class UpdateAvailable(
    val currentVersion: String,
    val release: GitHubReleaseInfo,
  ) : UpdateCheckResult

  data class NoReleaseFound(
    val repoSlug: String,
  ) : UpdateCheckResult

  data class Error(
    val message: String,
  ) : UpdateCheckResult
}

data class ParsedVersion(
  val major: Int = 0,
  val minor: Int = 0,
  val patch: Int = 0,
  val devRunNumber: Int? = null,
  val isSemver: Boolean = false,
  val isPrerelease: Boolean = false,
  val raw: String = "",
)

/**
 * Vérificateur de mises à jour basé sur l'API publique GitHub Releases.
 *
 * Conformité Google Play Creator Program : cette classe n'installe ni ne télécharge
 * aucun APK dans l'application. Elle vérifie uniquement la dernière release publiée
 * et fournit des URLs HTTPS GitHub vérifiées à ouvrir dans le navigateur système.
 */
object GitHubReleaseUpdater {

  private const val DEFAULT_API_BASE = "https://api.github.com"
  private const val LOG_SOURCE = "MAJ"

  private val ALLOWED_GITHUB_HOSTS = setOf(
    "github.com",
    "www.github.com",
    "api.github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
  )

  private val REPO_SEGMENT_REGEX = Regex("^[A-Za-z0-9_.-]+$")
  private val SEMVER_REGEX = Regex("^v?(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:[-+].*)?$", RegexOption.IGNORE_CASE)
  private val DEV_RUN_REGEX = Regex("^dev[-_]?(\\d+)$", RegexOption.IGNORE_CASE)

  private val defaultHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(8, TimeUnit.SECONDS)
      .readTimeout(10, TimeUnit.SECONDS)
      .followRedirects(true)
      .build()
  }

  /**
   * Normalise `proprietaire/depot` ou une URL `https://github.com/proprietaire/depot`
   * en slug canonique `proprietaire/depot`, ou `null` si l'entrée est invalide.
   */
  fun normalizeRepoSlug(raw: String): String? {
    val trimmed = raw.trim().removeSuffix("/")
    if (trimmed.isEmpty()) return null

    val candidate = when {
      trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("http://", ignoreCase = true) -> {
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "github.com" && host != "www.github.com") return null
        uri.path?.trim('/') ?: return null
      }
      else -> trimmed.trim('/')
    }

    val parts = candidate.split('/').filter { it.isNotBlank() }
    if (parts.size < 2) return null

    val owner = parts[0]
    val repo = parts[1].removeSuffix(".git")
    if (owner == "." || owner == ".." || repo == "." || repo == "..") return null
    if (!REPO_SEGMENT_REGEX.matches(owner) || !REPO_SEGMENT_REGEX.matches(repo)) return null
    if (repo.isEmpty()) return null

    return "$owner/$repo"
  }

  fun isSafeGitHubUrl(rawUrl: String): Boolean {
    val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    val host = uri.host?.lowercase() ?: return false
    return scheme == "https" && host in ALLOWED_GITHUB_HOSTS
  }

  fun parseVersion(tag: String): ParsedVersion {
    val clean = tag.trim()
    val devMatch = DEV_RUN_REGEX.matchEntire(clean)
    if (devMatch != null) {
      return ParsedVersion(
        devRunNumber = devMatch.groupValues[1].toIntOrNull(),
        isPrerelease = true,
        raw = clean,
      )
    }

    val semverMatch = SEMVER_REGEX.matchEntire(clean)
    if (semverMatch != null) {
      val major = semverMatch.groupValues[1].toIntOrNull() ?: 0
      val minor = semverMatch.groupValues[2].toIntOrNull() ?: 0
      val patch = semverMatch.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: 0
      val prerelease = clean.contains('-')
      return ParsedVersion(
        major = major,
        minor = minor,
        patch = patch,
        isSemver = true,
        isPrerelease = prerelease,
        raw = clean,
      )
    }

    return ParsedVersion(raw = clean)
  }

  fun isNewerVersion(
    currentVersion: String,
    candidateTag: String,
    currentRunNumber: Int = 0,
  ): Boolean {
    val current = parseVersion(currentVersion)
    val candidate = parseVersion(candidateTag)

    // Comparaison des builds de développement dev-<runNumber>
    if (candidate.devRunNumber != null) {
      if (currentRunNumber > 0) {
        return candidate.devRunNumber > currentRunNumber
      }
      if (current.devRunNumber != null) {
        return candidate.devRunNumber > current.devRunNumber
      }
      // Si l'app installée est un build local (-debug sans numéro de build), on considère
      // une release dev-<N> comme différente / potentiellement plus récente.
      return !currentVersion.equals(candidateTag, ignoreCase = true)
    }

    // Comparaison sémantique vX.Y.Z
    if (candidate.isSemver && current.isSemver) {
      val majCmp = candidate.major.compareTo(current.major)
      if (majCmp != 0) return majCmp > 0
      val minCmp = candidate.minor.compareTo(current.minor)
      if (minCmp != 0) return minCmp > 0
      val patCmp = candidate.patch.compareTo(current.patch)
      if (patCmp != 0) return patCmp > 0
      // Même numéro X.Y.Z : une release finale est plus récente qu'une préversion (-debug/-alpha)
      return current.isPrerelease && !candidate.isPrerelease
    }

    // Release sémantique face à un build dev
    if (candidate.isSemver && !current.isSemver) return true

    return candidateTag.isNotBlank() && !candidateTag.trim().equals(currentVersion.trim(), ignoreCase = true)
  }

  fun selectApkAsset(assets: List<ReleaseAsset>, targetKeyword: String): ReleaseAsset? {
    val keyword = targetKeyword.lowercase()
    val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
    if (apks.isEmpty()) return null
    return apks.firstOrNull {
      it.name.contains("photocast", ignoreCase = true) && it.name.contains(keyword, ignoreCase = true)
    } ?: apks.firstOrNull {
      it.name.contains(keyword, ignoreCase = true)
    } ?: if (apks.size == 1) apks.first() else null
  }

  fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
      String.format(java.util.Locale.FRANCE, "%.1f Mo", mb)
    } else {
      "${(bytes / 1024L).coerceAtLeast(1L)} Ko"
    }
  }

  suspend fun checkLatestRelease(
    rawRepoSlug: String,
    currentVersion: String,
    targetApkKeyword: String,
    includePrereleases: Boolean = false,
    currentRunNumber: Int = 0,
    apiBaseUrl: String = DEFAULT_API_BASE,
    httpClient: OkHttpClient = defaultHttpClient,
    validateUrls: Boolean = true,
  ): UpdateCheckResult = withContext(Dispatchers.IO) {
    val slug = normalizeRepoSlug(rawRepoSlug)
      ?: return@withContext UpdateCheckResult.Error(
        "Dépôt GitHub invalide. Utilise le format proprietaire/depot."
      )

    val base = apiBaseUrl.trimEnd('/')
    val releaseObj: JsonObject? = try {
      if (includePrereleases) {
        fetchFirstNonDraftRelease("$base/repos/$slug/releases?per_page=10", httpClient)
      } else {
        when (val latestRes = executeGet("$base/repos/$slug/releases/latest", httpClient)) {
          is HttpFetch.Success -> JsonParser.parseString(latestRes.body).takeIf { it.isJsonObject }?.asJsonObject
          is HttpFetch.NotFound -> {
            // Repli automatique si le dépôt ne contient que des préversions (ex. dev-*)
            PhotoCastLog.info(LOG_SOURCE, "Aucune release stable pour $slug, recherche des préversions.")
            fetchFirstNonDraftRelease("$base/repos/$slug/releases?per_page=10", httpClient)
          }
          is HttpFetch.Failure -> {
            PhotoCastLog.warn(LOG_SOURCE, "Vérification MAJ impossible : ${latestRes.message}")
            return@withContext UpdateCheckResult.Error(latestRes.message)
          }
        }
      }
    } catch (e: Exception) {
      val msg = "Erreur réseau ou réponse GitHub invalide."
      PhotoCastLog.error(LOG_SOURCE, msg, e)
      return@withContext UpdateCheckResult.Error(msg)
    }

    if (releaseObj == null) {
      PhotoCastLog.info(LOG_SOURCE, "Aucune release trouvée pour $slug.")
      return@withContext UpdateCheckResult.NoReleaseFound(slug)
    }

    val info = parseReleaseJson(
      obj = releaseObj,
      targetApkKeyword = targetApkKeyword,
      validateUrls = validateUrls,
    ) ?: return@withContext UpdateCheckResult.Error("Impossible de lire les informations de la release.")

    val newer = isNewerVersion(
      currentVersion = currentVersion,
      candidateTag = info.tagName,
      currentRunNumber = currentRunNumber,
    )
    if (newer) {
      PhotoCastLog.info(LOG_SOURCE, "Mise à jour disponible : ${info.tagName} (actuelle : $currentVersion).")
      UpdateCheckResult.UpdateAvailable(currentVersion = currentVersion, release = info)
    } else {
      PhotoCastLog.info(LOG_SOURCE, "Application à jour ($currentVersion, dernière : ${info.tagName}).")
      UpdateCheckResult.UpToDate(currentVersion = currentVersion, latestRelease = info)
    }
  }

  private fun fetchFirstNonDraftRelease(url: String, httpClient: OkHttpClient): JsonObject? {
    return when (val res = executeGet(url, httpClient)) {
      is HttpFetch.Success -> {
        val arr = JsonParser.parseString(res.body).takeIf { it.isJsonArray }?.asJsonArray ?: return null
        arr.firstOrNull { elem ->
          elem.isJsonObject && !(elem.asJsonObject.get("draft")?.asBoolean ?: false)
        }?.asJsonObject
      }
      is HttpFetch.NotFound -> null
      is HttpFetch.Failure -> throw IOException(res.message)
    }
  }

  internal fun parseReleaseJson(
    obj: JsonObject,
    targetApkKeyword: String,
    validateUrls: Boolean = true,
  ): GitHubReleaseInfo? {
    val tagName = obj.get("tag_name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
    val htmlUrl = obj.get("html_url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
    if (tagName.isEmpty() || htmlUrl.isEmpty()) return null
    if (validateUrls && !isSafeGitHubUrl(htmlUrl)) return null

    val title = obj.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty().ifEmpty { tagName }
    val body = obj.get("body")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
    val publishedAt = obj.get("published_at")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
    val isPrerelease = obj.get("prerelease")?.takeIf { !it.isJsonNull }?.asBoolean ?: false

    val assets = mutableListOf<ReleaseAsset>()
    val assetsArray = obj.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray
    if (assetsArray != null) {
      for (elem in assetsArray) {
        if (!elem.isJsonObject) continue
        val a = elem.asJsonObject
        val name = a.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val downloadUrl = a.get("browser_download_url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (name.isEmpty() || downloadUrl.isEmpty()) continue
        if (validateUrls && !isSafeGitHubUrl(downloadUrl)) continue
        val size = a.get("size")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
        val contentType = a.get("content_type")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val digest = a.get("digest")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
        assets.add(
          ReleaseAsset(
            name = name,
            downloadUrl = downloadUrl,
            sizeBytes = size,
            contentType = contentType,
            sha256Digest = digest,
          )
        )
      }
    }

    val matchingApk = selectApkAsset(assets, targetApkKeyword)
    return GitHubReleaseInfo(
      tagName = tagName,
      title = title,
      body = body,
      htmlUrl = htmlUrl,
      publishedAt = publishedAt,
      isPrerelease = isPrerelease,
      matchingApk = matchingApk,
      allAssets = assets,
    )
  }

  private sealed interface HttpFetch {
    data class Success(val body: String) : HttpFetch
    data object NotFound : HttpFetch
    data class Failure(val message: String) : HttpFetch
  }

  private fun executeGet(url: String, httpClient: OkHttpClient): HttpFetch {
    val request = Request.Builder()
      .url(url)
      .header("Accept", "application/vnd.github+json")
      .header("X-GitHub-Api-Version", "2022-11-28")
      .header("User-Agent", "PhotoCast-Android")
      .get()
      .build()

    return try {
      httpClient.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        when (response.code) {
          in 200..299 -> HttpFetch.Success(body)
          404 -> HttpFetch.NotFound
          403, 429 -> HttpFetch.Failure("Limite d'appels GitHub atteinte (HTTP ${response.code}). Réessaie plus tard.")
          else -> HttpFetch.Failure("GitHub a répondu HTTP ${response.code}.")
        }
      }
    } catch (e: IOException) {
      HttpFetch.Failure("Connexion à GitHub impossible. Vérifie l'accès Internet.")
    }
  }
}
