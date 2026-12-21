package com.photocast.shared

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PhotoCastCacheManagerTest {

  private lateinit var rootDir: File
  private lateinit var cacheManager: PhotoCastCacheManager

  @Before
  fun setUp() {
    rootDir = Files.createTempDirectory("photocast_cache_test").toFile()
    cacheManager = PhotoCastCacheManager(rootDir)
  }

  @After
  fun tearDown() {
    rootDir.deleteRecursively()
  }

  @Test
  fun purgeAll_whenFilesAndSubdirsExist_leavesDirectoryEmpty() {
    val thumbs = cacheManager.createTempSubdir("thumbnails")
    val converted = cacheManager.createTempSubdir("converted")
    val thumbFile = File(thumbs, "img_01.jpg").apply { writeBytes(ByteArray(128)) }
    val heicFile = File(converted, "photo_02.jpg").apply { writeBytes(ByteArray(256)) }

    assertTrue(thumbFile.exists())
    assertTrue(heicFile.exists())
    assertFalse(cacheManager.isEmpty())
    assertEquals(384L, cacheManager.sizeBytes())

    val result = cacheManager.purgeAll()

    assertTrue(result)
    assertFalse(cacheManager.cacheDirectory.exists())
    assertTrue(cacheManager.isEmpty())
    assertEquals(0L, cacheManager.sizeBytes())
  }

  @Test
  fun purgeAll_onStartupWithoutExistingDir_succeedsAndIsEmpty() {
    assertTrue(cacheManager.isEmpty())
    assertTrue(cacheManager.purgeAll())
    assertTrue(cacheManager.isEmpty())
  }

  @Test
  fun purgeAll_doesNotDeleteSiblingFilesOutsideDedicatedDir() {
    val outsideFile = File(rootDir, "outside_keep.tmp").apply { writeText("keep") }
    val thumbs = cacheManager.createTempSubdir("thumbnails")
    File(thumbs, "remove.jpg").writeText("remove")

    assertTrue(cacheManager.purgeAll())
    assertTrue(outsideFile.exists())
    assertTrue(cacheManager.isEmpty())
  }
}
