package com.photocast.shared.update

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseUpdaterTest {

  @Test
  fun normalizeRepoSlug_acceptsValidInputsAndRejectsUntrustedOrMalformed() {
    assertEquals("owner/PhotoCast", GitHubReleaseUpdater.normalizeRepoSlug("owner/PhotoCast"))
    assertEquals("owner/PhotoCast", GitHubReleaseUpdater.normalizeRepoSlug("  https://github.com/owner/PhotoCast/  "))
    assertEquals("owner/PhotoCast", GitHubReleaseUpdater.normalizeRepoSlug("https://github.com/owner/PhotoCast.git"))
    assertEquals("my-org/my_app.android", GitHubReleaseUpdater.normalizeRepoSlug("my-org/my_app.android"))

    assertNull(GitHubReleaseUpdater.normalizeRepoSlug(""))
    assertNull(GitHubReleaseUpdater.normalizeRepoSlug("onlyone"))
    assertNull(GitHubReleaseUpdater.normalizeRepoSlug("https://evil.example.com/owner/repo"))
    assertNull(GitHubReleaseUpdater.normalizeRepoSlug("../secret"))
    assertNull(GitHubReleaseUpdater.normalizeRepoSlug("owner/.."))
  }

  @Test
  fun isSafeGitHubUrl_allowsOnlyHttpsGitHubHosts() {
    assertTrue(GitHubReleaseUpdater.isSafeGitHubUrl("https://github.com/owner/repo/releases/tag/v1.0.0"))
    assertTrue(GitHubReleaseUpdater.isSafeGitHubUrl("https://objects.githubusercontent.com/assets/file.apk"))
    assertTrue(GitHubReleaseUpdater.isSafeGitHubUrl("https://release-assets.githubusercontent.com/assets/file.apk"))

    assertFalse(GitHubReleaseUpdater.isSafeGitHubUrl("http://github.com/owner/repo/releases"))
    assertFalse(GitHubReleaseUpdater.isSafeGitHubUrl("https://evil.com/owner/repo.apk"))
    assertFalse(GitHubReleaseUpdater.isSafeGitHubUrl("javascript:alert(1)"))
  }

  @Test
  fun isNewerVersion_handlesSemverAndDevRunNumbers() {
    assertTrue(GitHubReleaseUpdater.isNewerVersion("0.1.0", "v0.2.0"))
    assertTrue(GitHubReleaseUpdater.isNewerVersion("0.1.0-debug", "v0.1.0"))
    assertFalse(GitHubReleaseUpdater.isNewerVersion("0.2.0", "v0.1.9"))
    assertFalse(GitHubReleaseUpdater.isNewerVersion("0.2.0", "v0.2.0"))

    assertTrue(GitHubReleaseUpdater.isNewerVersion("0.1.0-debug", "dev-12", currentRunNumber = 5))
    assertFalse(GitHubReleaseUpdater.isNewerVersion("0.1.0-debug", "dev-5", currentRunNumber = 12))
    assertFalse(GitHubReleaseUpdater.isNewerVersion("0.1.0-debug", "dev-5", currentRunNumber = 5))

    assertTrue(GitHubReleaseUpdater.isNewerVersion("dev-3", "v0.1.0"))
  }

  @Test
  fun selectApkAsset_picksMatchingModuleApk() {
    val assets = listOf(
      ReleaseAsset("photocast-phone-debug.apk", "https://github.com/o/r/releases/download/v1/phone.apk", 23_000_000L),
      ReleaseAsset("photocast-tv-debug.apk", "https://github.com/o/r/releases/download/v1/tv.apk", 27_000_000L),
      ReleaseAsset("notes.txt", "https://github.com/o/r/releases/download/v1/notes.txt", 128L),
    )

    assertEquals("photocast-phone-debug.apk", GitHubReleaseUpdater.selectApkAsset(assets, "phone")?.name)
    assertEquals("photocast-tv-debug.apk", GitHubReleaseUpdater.selectApkAsset(assets, "tv")?.name)
    assertNull(GitHubReleaseUpdater.selectApkAsset(assets, "wear"))
  }

  @Test
  fun checkLatestRelease_detectsStableUpdateAndFiltersUnsafeAssetUrls() = runBlocking {
    val latestJson = """
      {
        "tag_name": "v0.2.0",
        "name": "PhotoCast 0.2.0",
        "body": "Corrections TV et albums.",
        "html_url": "https://github.com/demo/photocast/releases/tag/v0.2.0",
        "published_at": "2026-12-22T10:00:00Z",
        "prerelease": false,
        "draft": false,
        "assets": [
          {
            "name": "photocast-phone-debug.apk",
            "browser_download_url": "https://github.com/demo/photocast/releases/download/v0.2.0/photocast-phone-debug.apk",
            "size": 24117248
          },
          {
            "name": "photocast-tv-debug.apk",
            "browser_download_url": "https://evil.example.com/fake-tv.apk",
            "size": 1000
          }
        ]
      }
    """.trimIndent()

    withMockHttpServer(mapOf("/repos/demo/photocast/releases/latest" to (200 to latestJson))) { baseUrl ->
      val phoneResult = GitHubReleaseUpdater.checkLatestRelease(
        rawRepoSlug = "demo/photocast",
        currentVersion = "0.1.0-debug",
        targetApkKeyword = "phone",
        apiBaseUrl = baseUrl,
      )
      assertTrue(phoneResult is UpdateCheckResult.UpdateAvailable)
      val release = (phoneResult as UpdateCheckResult.UpdateAvailable).release
      assertEquals("v0.2.0", release.tagName)
      assertEquals("photocast-phone-debug.apk", release.matchingApk?.name)
      assertEquals(1, release.allAssets.size) // L'URL non-GitHub est rejetée

      val tvResult = GitHubReleaseUpdater.checkLatestRelease(
        rawRepoSlug = "demo/photocast",
        currentVersion = "0.2.0",
        targetApkKeyword = "tv",
        apiBaseUrl = baseUrl,
      )
      assertTrue(tvResult is UpdateCheckResult.UpToDate)
    }
  }

  @Test
  fun checkLatestRelease_fallsBackToPrereleaseWhenLatestIs404_andHandlesRateLimit() = runBlocking {
    val releasesJson = """
      [
        {
          "tag_name": "dev-99",
          "name": "Draft ignored",
          "html_url": "https://github.com/demo/photocast/releases/tag/dev-99",
          "prerelease": true,
          "draft": true,
          "assets": []
        },
        {
          "tag_name": "dev-42",
          "name": "PhotoCast build 42",
          "body": "Build automatique.",
          "html_url": "https://github.com/demo/photocast/releases/tag/dev-42",
          "published_at": "2026-12-22T09:00:00Z",
          "prerelease": true,
          "draft": false,
          "assets": [
            {
              "name": "photocast-tv-debug.apk",
              "browser_download_url": "https://github.com/demo/photocast/releases/download/dev-42/photocast-tv-debug.apk",
              "size": 28311552
            }
          ]
        }
      ]
    """.trimIndent()

    withMockHttpServer(
      mapOf(
        "/repos/demo/photocast/releases/latest" to (404 to "{}"),
        "/repos/demo/photocast/releases?per_page=10" to (200 to releasesJson),
        "/repos/demo/limited/releases/latest" to (403 to "{}"),
      )
    ) { baseUrl ->
      val fallbackRes = GitHubReleaseUpdater.checkLatestRelease(
        rawRepoSlug = "demo/photocast",
        currentVersion = "0.1.0-debug",
        targetApkKeyword = "tv",
        includePrereleases = false,
        currentRunNumber = 10,
        apiBaseUrl = baseUrl,
      )
      assertTrue(fallbackRes is UpdateCheckResult.UpdateAvailable)
      val release = (fallbackRes as UpdateCheckResult.UpdateAvailable).release
      assertEquals("dev-42", release.tagName)
      assertTrue(release.isPrerelease)
      assertNotNull(release.matchingApk)

      val limitedRes = GitHubReleaseUpdater.checkLatestRelease(
        rawRepoSlug = "demo/limited",
        currentVersion = "0.1.0",
        targetApkKeyword = "phone",
        apiBaseUrl = baseUrl,
      )
      assertTrue(limitedRes is UpdateCheckResult.Error)
      assertTrue((limitedRes as UpdateCheckResult.Error).message.contains("403"))
    }
  }

  private suspend fun withMockHttpServer(
    routes: Map<String, Pair<Int, String>>,
    block: suspend (String) -> Unit,
  ) {
    val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val executor = Executors.newCachedThreadPool()
    val running = java.util.concurrent.atomic.AtomicBoolean(true)

    val acceptFuture = executor.submit {
      while (running.get()) {
        val socket = try {
          server.accept()
        } catch (_: Exception) {
          break
        }
        executor.submit {
          socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val requestLine = reader.readLine() ?: return@use
            while (true) {
              val line = reader.readLine() ?: break
              if (line.isEmpty()) break
            }
            val path = requestLine.split(" ").getOrNull(1).orEmpty()
            val (status, body) = routes[path] ?: (404 to "{}")
            val bytes = body.toByteArray(Charsets.UTF_8)
            val statusText = when (status) {
              200 -> "OK"
              403 -> "Forbidden"
              else -> "Not Found"
            }
            val out = s.getOutputStream()
            val header =
              "HTTP/1.1 $status $statusText\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
            out.write(header.toByteArray(Charsets.US_ASCII))
            out.write(bytes)
            out.flush()
          }
        }
      }
    }

    try {
      block("http://127.0.0.1:${server.localPort}")
    } finally {
      running.set(false)
      runCatching { server.close() }
      runCatching { acceptFuture.cancel(true) }
      executor.shutdownNow()
    }
  }
}
