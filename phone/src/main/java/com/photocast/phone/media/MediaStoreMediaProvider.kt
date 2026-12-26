package com.photocast.phone.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import com.photocast.shared.PhotoCastConstants
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.media.AlbumInfo
import com.photocast.shared.media.EncodedMedia
import com.photocast.shared.media.MediaItem
import com.photocast.shared.media.MediaMemoryCache
import android.provider.OpenableColumns
import com.photocast.shared.media.ImageSamplingMath
import com.photocast.shared.media.MediaPage
import com.photocast.shared.media.MediaType
import com.photocast.shared.media.MusicTrackInfo
import com.photocast.shared.media.PhoneMediaProvider
import com.photocast.shared.media.VideoStreamHandle
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Accès réel à MediaStore (y compris l'accès partiel Android 14+).
 * N'expose STRICTEMENT que les albums sélectionnés par l'utilisateur.
 * Privilégie le cache mémoire (LruCache) pour les miniatures.
 */
class MediaStoreMediaProvider(
  context: Context,
) : PhoneMediaProvider {

  private val resolver: ContentResolver = context.applicationContext.contentResolver
  private val thumbCache = MediaMemoryCache(maxBytes = 12 * 1024 * 1024)

  private val itemIndex = ConcurrentHashMap<Long, MediaItem>()

  private data class CachedMediaList(
    val albumIds: Set<String>,
    val items: List<MediaItem>,
  )

  private val mediaListLock = Any()

  @Volatile
  private var cachedMediaList: CachedMediaList? = null

  private val galleryObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
    override fun onChange(selfChange: Boolean) {
      invalidateMediaCache()
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
      invalidateMediaCache()
    }
  }

  @Volatile
  private var sharedAlbumIds: Set<String> = emptySet()

  @Volatile
  private var selectedMusicUri: Uri? = null

  @Volatile
  private var selectedMusicInfo: MusicTrackInfo = MusicTrackInfo()

  private val musicVersionCounter = AtomicLong(0L)

  init {
    runCatching {
      resolver.registerContentObserver(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        true,
        galleryObserver,
      )
      resolver.registerContentObserver(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        true,
        galleryObserver,
      )
    }.onFailure { err ->
      PhotoCastLog.warn("MediaStore", "ContentObserver galerie non enregistré : ${err.message ?: err.javaClass.simpleName}")
    }
  }

  fun invalidateMediaCache() {
    cachedMediaList = null
  }

  fun setSharedAlbums(albumIds: Set<String>) {
    val next = albumIds.toSet()
    if (next != sharedAlbumIds) {
      sharedAlbumIds = next
      cachedMediaList = null
      itemIndex.entries.removeIf { !sharedAlbumIds.contains(it.value.albumId) }
    }
  }

  fun getSharedAlbums(): Set<String> = sharedAlbumIds

  fun setMusicTrack(uri: Uri): MusicTrackInfo {
    var displayName = "Musique locale"
    var sizeBytes = 0L
    runCatching {
      resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
          val nameCol = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          val sizeCol = cursor.getColumnIndex(OpenableColumns.SIZE)
          if (nameCol >= 0 && !cursor.isNull(nameCol)) {
            displayName = cursor.getString(nameCol).ifBlank { displayName }
          }
          if (sizeCol >= 0 && !cursor.isNull(sizeCol)) {
            sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
          }
        }
      }
    }
    val mimeType = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "audio/mpeg"
    val info = MusicTrackInfo(
      available = true,
      displayName = displayName,
      mimeType = mimeType,
      sizeBytes = sizeBytes,
      version = musicVersionCounter.incrementAndGet(),
    )
    selectedMusicUri = uri
    selectedMusicInfo = info
    PhotoCastLog.info("Musique", "Piste sélectionnée : $displayName ($mimeType)")
    return info
  }

  fun clearMusicTrack(): MusicTrackInfo {
    selectedMusicUri = null
    val cleared = MusicTrackInfo(available = false, version = musicVersionCounter.incrementAndGet())
    selectedMusicInfo = cleared
    PhotoCastLog.info("Musique", "Piste musicale retirée.")
    return cleared
  }

  override fun getMusicInfo(): MusicTrackInfo = selectedMusicInfo

  override fun openMusicStream(): VideoStreamHandle? {
    val uri = selectedMusicUri ?: return null
    val info = selectedMusicInfo
    val pfd = runCatching { resolver.openFileDescriptor(uri, "r") }
      .onFailure { err ->
        PhotoCastLog.error("Musique", "Ouverture audio impossible", err)
      }
      .getOrNull() ?: return null
    val length = pfd.statSize.takeIf { it > 0L } ?: info.sizeBytes
    if (length <= 0L) {
      runCatching { pfd.close() }
      PhotoCastLog.warn("Musique", "Fichier audio ignoré : taille nulle ou inconnue.")
      return null
    }
    val stream = FileInputStream(pfd.fileDescriptor)
    return VideoStreamHandle(
      inputStream = object : java.io.FilterInputStream(stream) {
        override fun skip(n: Long): Long {
          if (n <= 0L) return 0L
          return runCatching {
            val channel = stream.channel
            val current = channel.position()
            val target = (current + n).coerceAtMost(length)
            channel.position(target)
            target - current
          }.getOrElse {
            super.skip(n)
          }
        }

        override fun close() {
          try {
            super.close()
          } finally {
            runCatching { pfd.close() }
          }
        }
      },
      totalLength = length,
      contentType = info.mimeType.ifBlank { "audio/mpeg" },
    )
  }

  private val albumCoverMap = ConcurrentHashMap<String, Pair<Long, MediaType>>()

  fun clearMemoryCache() {
    thumbCache.clear()
    cachedMediaList = null
    itemIndex.clear()
    albumCoverMap.clear()
    selectedMusicUri = null
    selectedMusicInfo = MusicTrackInfo()
  }

  fun loadAlbumPreviewBitmap(albumId: String, sizePx: Int = 180): Bitmap? {
    val cover = albumCoverMap[albumId] ?: return null
    return loadPreviewBitmap(cover.first, cover.second == MediaType.VIDEO, sizePx)
  }

  fun loadItemPreviewBitmap(itemId: Long, isVideo: Boolean, sizePx: Int = 520): Bitmap? {
    if (itemId <= 0L) return null
    return loadPreviewBitmap(itemId, isVideo, sizePx)
  }

  private fun loadPreviewBitmap(itemId: Long, isVideo: Boolean, sizePx: Int): Bitmap? {
    val uri = if (isVideo) {
      ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, itemId)
    } else {
      ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, itemId)
    }
    return runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        resolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
      } else {
        decodeSampledBitmap(uri, sizePx, sizePx)
      }
    }.getOrNull()
  }

  override fun listAlbums(): List<AlbumInfo> {
    data class AlbumAcc(val name: String, val count: Int, val coverId: Long, val coverType: MediaType)
    val counts = LinkedHashMap<String, AlbumAcc>()
    val imgCounts = LinkedHashMap<String, Triple<String, Int, Long>>()
    queryMediaAlbums(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, imgCounts)
    imgCounts.forEach { (id, triple) ->
      counts[id] = AlbumAcc(triple.first, triple.second, triple.third, MediaType.PHOTO)
    }
    val vidCounts = LinkedHashMap<String, Triple<String, Int, Long>>()
    queryMediaAlbums(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, vidCounts)
    vidCounts.forEach { (id, triple) ->
      val prev = counts[id]
      if (prev != null) {
        counts[id] = prev.copy(count = prev.count + triple.second)
      } else {
        counts[id] = AlbumAcc(triple.first, triple.second, triple.third, MediaType.VIDEO)
      }
    }
    val newCovers = HashMap<String, Pair<Long, MediaType>>()
    val albums = counts.entries
      .map { (id, acc) ->
        if (acc.coverId > 0L) newCovers[id] = acc.coverId to acc.coverType
        AlbumInfo(id = id, name = acc.name, count = acc.count, coverItemId = acc.coverId)
      }
      .sortedByDescending { it.count }
    albumCoverMap.putAll(newCovers)
    if (newCovers.isNotEmpty()) {
      albumCoverMap.keys.retainAll(newCovers.keys)
    }
    PhotoCastLog.info("MediaStore", "${albums.size} album(s) détecté(s).")
    return albums
  }

  private fun queryMediaAlbums(uri: Uri, target: MutableMap<String, Triple<String, Int, Long>>) {
    val projection = arrayOf(
      MediaStore.MediaColumns._ID,
      MediaStore.MediaColumns.BUCKET_ID,
      MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
    )
    runCatching {
      resolver.query(uri, projection, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { cursor ->
        val itemIdCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
        val idCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
        val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        while (cursor.moveToNext()) {
          val id = if (idCol >= 0) cursor.getString(idCol) ?: "default" else "default"
          val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "Sans nom" else "Sans nom"
          val itemId = if (itemIdCol >= 0) cursor.getLong(itemIdCol) else 0L
          val prev = target[id]
          if (prev == null) {
            target[id] = Triple(name, 1, itemId)
          } else {
            target[id] = Triple(prev.first, prev.second + 1, if (prev.third > 0L) prev.third else itemId)
          }
        }
      }
    }.onFailure { err ->
      PhotoCastLog.error("MediaStore", "Erreur lecture albums", err)
    }
  }

  override fun listMedia(offset: Int, limit: Int): MediaPage {
    val allowed = sharedAlbumIds
    if (allowed.isEmpty()) {
      return MediaPage(items = emptyList(), totalCount = 0, offset = offset, limit = limit)
    }

    val allItems = getOrLoadMediaList(allowed)
    val total = allItems.size
    val safeOffset = offset.coerceIn(0, total)
    val safeEnd = (safeOffset + limit).coerceAtMost(total)
    return MediaPage(
      items = allItems.subList(safeOffset, safeEnd).toList(),
      totalCount = total,
      offset = safeOffset,
      limit = limit,
    )
  }

  private fun getOrLoadMediaList(allowed: Set<String>): List<MediaItem> {
    cachedMediaList?.let { cached ->
      if (cached.albumIds == allowed) return cached.items
    }
    return synchronized(mediaListLock) {
      cachedMediaList?.let { cached ->
        if (cached.albumIds == allowed) return@synchronized cached.items
      }
      val loaded = mutableListOf<MediaItem>()
      loaded.addAll(queryImages(allowed))
      loaded.addAll(queryVideos(allowed))
      loaded.sortByDescending { it.dateTakenMillis }
      val newIds = HashSet<Long>(loaded.size)
      loaded.forEach {
        newIds.add(it.id)
        itemIndex[it.id] = it
      }
      itemIndex.keys.retainAll(newIds)
      val snapshot = loaded.toList()
      cachedMediaList = CachedMediaList(albumIds = allowed, items = snapshot)
      PhotoCastLog.info("MediaStore", "Liste média mise en cache (${snapshot.size} élément(s)).")
      snapshot
    }
  }

  override fun loadThumbnail(id: Long, targetWidth: Int, targetHeight: Int): EncodedMedia? {
    val key = "th_${id}_${targetWidth}x$targetHeight"
    thumbCache.get(key)?.let { cached ->
      return EncodedMedia(bytes = cached, contentType = "image/jpeg", width = targetWidth, height = targetHeight)
    }

    val item = findAllowedItem(id) ?: return null
    val uri = contentUriFor(item)

    val bitmap = runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        resolver.loadThumbnail(uri, Size(targetWidth, targetHeight), null)
      } else {
        decodeSampledBitmap(uri, targetWidth, targetHeight)
      }
    }.onFailure { err ->
      PhotoCastLog.warn("MediaStore", "Miniature id=$id échouée : ${err.message ?: err.javaClass.simpleName}")
    }.getOrNull() ?: return null

    return try {
      val bytes = compressJpeg(bitmap, quality = 78)
      thumbCache.put(key, bytes)
      EncodedMedia(
        bytes = bytes,
        contentType = "image/jpeg",
        width = bitmap.width,
        height = bitmap.height,
      )
    } finally {
      bitmap.recycle()
    }
  }

  override fun loadPhoto(id: Long, maxWidth: Int, maxHeight: Int): EncodedMedia? {
    val item = findAllowedItem(id) ?: return null
    if (item.type != MediaType.PHOTO) return null

    val cappedW = maxWidth.coerceIn(256, PhotoCastConstants.MAX_PHOTO_DIMENSION_PX)
    val cappedH = maxHeight.coerceIn(256, PhotoCastConstants.MAX_PHOTO_DIMENSION_PX)
    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

    // Décodage natif ImageDecoder sur API 28+ (convertit HEIC/HEIF, applique EXIF, échantillonne avant allocation)
    val bitmap = try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(resolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
          decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
          decoder.isMutableRequired = false
          val target = ImageSamplingMath.computeScaledDimensions(
            srcWidth = info.size.width.coerceAtLeast(1),
            srcHeight = info.size.height.coerceAtLeast(1),
            maxWidth = cappedW,
            maxHeight = cappedH,
          )
          decoder.setTargetSize(target.width, target.height)
        }
      } else {
        decodeSampledBitmap(uri, cappedW, cappedH)
      }
    } catch (oom: OutOfMemoryError) {
      PhotoCastLog.warn("MediaStore", "Mémoire insuffisante photo id=$id, nouvelle tentative réduite.")
      decodeSampledBitmap(uri, (cappedW / 2).coerceAtLeast(480), (cappedH / 2).coerceAtLeast(270))
    } catch (err: Throwable) {
      PhotoCastLog.warn("MediaStore", "Décodage photo id=$id échoué : ${err.message ?: err.javaClass.simpleName}")
      null
    } ?: return null

    return try {
      val bytes = compressJpeg(bitmap, quality = 84)
      EncodedMedia(
        bytes = bytes,
        contentType = "image/jpeg",
        width = bitmap.width,
        height = bitmap.height,
      )
    } catch (_: OutOfMemoryError) {
      PhotoCastLog.warn("MediaStore", "Compression JPEG OOM photo id=$id")
      null
    } finally {
      bitmap.recycle()
    }
  }

  override fun openVideoStream(id: Long): VideoStreamHandle? {
    val item = findAllowedItem(id) ?: run {
      PhotoCastLog.warn("MediaStore", "Vidéo id=$id introuvable ou hors albums partagés.")
      return null
    }
    if (item.type != MediaType.VIDEO) return null
    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
    val pfd = runCatching { resolver.openFileDescriptor(uri, "r") }
      .onFailure { err ->
        PhotoCastLog.error("MediaStore", "Ouverture vidéo id=$id impossible", err)
      }
      .getOrNull() ?: return null
    val length = pfd.statSize.takeIf { it > 0L } ?: item.sizeBytes
    if (length <= 0L) {
      runCatching { pfd.close() }
      PhotoCastLog.warn("MediaStore", "Vidéo id=$id ignorée : taille nulle ou inconnue.")
      return null
    }
    val stream = FileInputStream(pfd.fileDescriptor)
    return VideoStreamHandle(
      inputStream = object : java.io.FilterInputStream(stream) {
        override fun skip(n: Long): Long {
          if (n <= 0L) return 0L
          return runCatching {
            val channel = stream.channel
            val current = channel.position()
            val target = (current + n).coerceAtMost(length)
            channel.position(target)
            target - current
          }.getOrElse {
            super.skip(n)
          }
        }

        override fun close() {
          try {
            super.close()
          } finally {
            runCatching { pfd.close() }
          }
        }
      },
      totalLength = length,
      contentType = item.mimeType.ifBlank { "video/mp4" },
    )
  }

  private fun queryImages(allowedAlbums: Set<String>): List<MediaItem> {
    val items = mutableListOf<MediaItem>()
    val baseProjection = arrayOf(
      MediaStore.Images.Media._ID,
      MediaStore.Images.Media.DISPLAY_NAME,
      MediaStore.Images.Media.BUCKET_ID,
      MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
      MediaStore.Images.Media.MIME_TYPE,
      MediaStore.Images.Media.DATE_TAKEN,
      MediaStore.Images.Media.DATE_ADDED,
      MediaStore.Images.Media.WIDTH,
      MediaStore.Images.Media.HEIGHT,
      MediaStore.Images.Media.SIZE,
    )
    val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      baseProjection + MediaStore.MediaColumns.IS_FAVORITE
    } else {
      baseProjection
    }
    runCatching {
      resolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        projection,
        null,
        null,
        "${MediaStore.Images.Media.DATE_ADDED} DESC",
      )?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
        val bucketIdCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_ID)
        val bucketNameCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
        val dateTakenCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
        val dateAddedCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
        val wCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
        val hCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
        val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
        val favCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          cursor.getColumnIndex(MediaStore.MediaColumns.IS_FAVORITE)
        } else {
          -1
        }

        while (cursor.moveToNext()) {
          val bucketId = if (bucketIdCol >= 0) cursor.getString(bucketIdCol) ?: "default" else "default"
          if (!allowedAlbums.contains(bucketId)) continue
          val dateTaken = if (dateTakenCol >= 0 && !cursor.isNull(dateTakenCol)) {
            cursor.getLong(dateTakenCol)
          } else if (dateAddedCol >= 0) {
            cursor.getLong(dateAddedCol) * 1000L
          } else {
            0L
          }
          items.add(
            MediaItem(
              id = cursor.getLong(idCol),
              displayName = cursor.getString(nameCol) ?: "Photo",
              albumId = bucketId,
              albumName = if (bucketNameCol >= 0) cursor.getString(bucketNameCol) ?: "Album" else "Album",
              mimeType = cursor.getString(mimeCol) ?: "image/jpeg",
              type = MediaType.PHOTO,
              dateTakenMillis = dateTaken,
              width = if (wCol >= 0) cursor.getInt(wCol) else 0,
              height = if (hCol >= 0) cursor.getInt(hCol) else 0,
              sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L,
              isFavorite = favCol >= 0 && cursor.getInt(favCol) == 1,
            )
          )
        }
      }
    }
    return items
  }

  private fun queryVideos(allowedAlbums: Set<String>): List<MediaItem> {
    val items = mutableListOf<MediaItem>()
    val baseProjection = arrayOf(
      MediaStore.Video.Media._ID,
      MediaStore.Video.Media.DISPLAY_NAME,
      MediaStore.Video.Media.BUCKET_ID,
      MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
      MediaStore.Video.Media.MIME_TYPE,
      MediaStore.Video.Media.DATE_TAKEN,
      MediaStore.Video.Media.DATE_ADDED,
      MediaStore.Video.Media.WIDTH,
      MediaStore.Video.Media.HEIGHT,
      MediaStore.Video.Media.SIZE,
      MediaStore.Video.Media.DURATION,
    )
    val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      baseProjection + MediaStore.MediaColumns.IS_FAVORITE
    } else {
      baseProjection
    }
    runCatching {
      resolver.query(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        projection,
        null,
        null,
        "${MediaStore.Video.Media.DATE_ADDED} DESC",
      )?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
        val bucketIdCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_ID)
        val bucketNameCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
        val dateTakenCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_TAKEN)
        val dateAddedCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
        val wCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
        val hCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
        val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
        val durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
        val favCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          cursor.getColumnIndex(MediaStore.MediaColumns.IS_FAVORITE)
        } else {
          -1
        }

        while (cursor.moveToNext()) {
          val bucketId = if (bucketIdCol >= 0) cursor.getString(bucketIdCol) ?: "default" else "default"
          if (!allowedAlbums.contains(bucketId)) continue
          val dateTaken = if (dateTakenCol >= 0 && !cursor.isNull(dateTakenCol)) {
            cursor.getLong(dateTakenCol)
          } else if (dateAddedCol >= 0) {
            cursor.getLong(dateAddedCol) * 1000L
          } else {
            0L
          }
          items.add(
            MediaItem(
              id = cursor.getLong(idCol),
              displayName = cursor.getString(nameCol) ?: "Vidéo",
              albumId = bucketId,
              albumName = if (bucketNameCol >= 0) cursor.getString(bucketNameCol) ?: "Album" else "Album",
              mimeType = cursor.getString(mimeCol) ?: "video/mp4",
              type = MediaType.VIDEO,
              dateTakenMillis = dateTaken,
              width = if (wCol >= 0) cursor.getInt(wCol) else 0,
              height = if (hCol >= 0) cursor.getInt(hCol) else 0,
              sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L,
              durationMillis = if (durCol >= 0) cursor.getLong(durCol) else 0L,
              isFavorite = favCol >= 0 && cursor.getInt(favCol) == 1,
            )
          )
        }
      }
    }
    return items
  }

  private fun findAllowedItem(id: Long): MediaItem? {
    val allowed = sharedAlbumIds
    if (allowed.isEmpty()) return null
    itemIndex[id]?.let { cached ->
      if (allowed.contains(cached.albumId)) return cached
    }
    val found = queryImageById(id, allowed) ?: queryVideoById(id, allowed)
    if (found != null) {
      itemIndex[found.id] = found
    }
    return found
  }

  private fun queryImageById(id: Long, allowedAlbums: Set<String>): MediaItem? {
    val projection = arrayOf(
      MediaStore.Images.Media._ID,
      MediaStore.Images.Media.DISPLAY_NAME,
      MediaStore.Images.Media.BUCKET_ID,
      MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
      MediaStore.Images.Media.MIME_TYPE,
      MediaStore.Images.Media.DATE_TAKEN,
      MediaStore.Images.Media.DATE_ADDED,
      MediaStore.Images.Media.WIDTH,
      MediaStore.Images.Media.HEIGHT,
      MediaStore.Images.Media.SIZE,
    )
    return runCatching {
      resolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        projection,
        "${MediaStore.Images.Media._ID} = ?",
        arrayOf(id.toString()),
        null,
      )?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val bucketIdCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_ID)
        val bucketId = if (bucketIdCol >= 0) cursor.getString(bucketIdCol) ?: "default" else "default"
        if (!allowedAlbums.contains(bucketId)) return@use null
        val dateTakenCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
        val dateAddedCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
        val dateTaken = if (dateTakenCol >= 0 && !cursor.isNull(dateTakenCol)) {
          cursor.getLong(dateTakenCol)
        } else if (dateAddedCol >= 0) {
          cursor.getLong(dateAddedCol) * 1000L
        } else {
          0L
        }
        MediaItem(
          id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)),
          displayName = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)) ?: "Photo",
          albumId = bucketId,
          albumName = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            .takeIf { it >= 0 }?.let { cursor.getString(it) } ?: "Album",
          mimeType = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)) ?: "image/jpeg",
          type = MediaType.PHOTO,
          dateTakenMillis = dateTaken,
          width = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH).takeIf { it >= 0 }?.let { cursor.getInt(it) } ?: 0,
          height = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT).takeIf { it >= 0 }?.let { cursor.getInt(it) } ?: 0,
          sizeBytes = cursor.getColumnIndex(MediaStore.Images.Media.SIZE).takeIf { it >= 0 }?.let { cursor.getLong(it) } ?: 0L,
        )
      }
    }.getOrNull()
  }

  private fun queryVideoById(id: Long, allowedAlbums: Set<String>): MediaItem? {
    val projection = arrayOf(
      MediaStore.Video.Media._ID,
      MediaStore.Video.Media.DISPLAY_NAME,
      MediaStore.Video.Media.BUCKET_ID,
      MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
      MediaStore.Video.Media.MIME_TYPE,
      MediaStore.Video.Media.DATE_TAKEN,
      MediaStore.Video.Media.DATE_ADDED,
      MediaStore.Video.Media.WIDTH,
      MediaStore.Video.Media.HEIGHT,
      MediaStore.Video.Media.SIZE,
      MediaStore.Video.Media.DURATION,
    )
    return runCatching {
      resolver.query(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        projection,
        "${MediaStore.Video.Media._ID} = ?",
        arrayOf(id.toString()),
        null,
      )?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val bucketIdCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_ID)
        val bucketId = if (bucketIdCol >= 0) cursor.getString(bucketIdCol) ?: "default" else "default"
        if (!allowedAlbums.contains(bucketId)) return@use null
        val dateTakenCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_TAKEN)
        val dateAddedCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
        val dateTaken = if (dateTakenCol >= 0 && !cursor.isNull(dateTakenCol)) {
          cursor.getLong(dateTakenCol)
        } else if (dateAddedCol >= 0) {
          cursor.getLong(dateAddedCol) * 1000L
        } else {
          0L
        }
        MediaItem(
          id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)),
          displayName = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)) ?: "Vidéo",
          albumId = bucketId,
          albumName = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            .takeIf { it >= 0 }?.let { cursor.getString(it) } ?: "Album",
          mimeType = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)) ?: "video/mp4",
          type = MediaType.VIDEO,
          dateTakenMillis = dateTaken,
          width = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH).takeIf { it >= 0 }?.let { cursor.getInt(it) } ?: 0,
          height = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT).takeIf { it >= 0 }?.let { cursor.getInt(it) } ?: 0,
          sizeBytes = cursor.getColumnIndex(MediaStore.Video.Media.SIZE).takeIf { it >= 0 }?.let { cursor.getLong(it) } ?: 0L,
          durationMillis = cursor.getColumnIndex(MediaStore.Video.Media.DURATION).takeIf { it >= 0 }?.let { cursor.getLong(it) } ?: 0L,
        )
      }
    }.getOrNull()
  }

  private fun contentUriFor(item: MediaItem): Uri = when (item.type) {
    MediaType.PHOTO -> ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, item.id)
    MediaType.VIDEO -> ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, item.id)
  }

  private fun decodeSampledBitmap(uri: Uri, reqW: Int, reqH: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
      resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    }
    val rawW = bounds.outWidth
    val rawH = bounds.outHeight
    if (rawW <= 0 || rawH <= 0) return null

    var sample = ImageSamplingMath.computeInSampleSize(rawW, rawH, reqW, reqH)
    var decoded: Bitmap? = null
    repeat(3) {
      val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
      }
      decoded = try {
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
      } catch (_: OutOfMemoryError) {
        sample *= 2
        null
      }
      if (decoded != null) return@repeat
    }
    val source = decoded ?: return null
    val target = ImageSamplingMath.computeScaledDimensions(source.width, source.height, reqW, reqH)
    return if (target.width < source.width || target.height < source.height) {
      val out = Bitmap.createScaledBitmap(source, target.width, target.height, true)
      if (out !== source) source.recycle()
      out
    } else {
      source
    }
  }

  private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
    val out = ByteArrayOutputStream(32 * 1024)
    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
    return out.toByteArray()
  }
}
