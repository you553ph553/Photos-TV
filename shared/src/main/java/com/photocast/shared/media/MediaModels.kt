package com.photocast.shared.media

enum class MediaType {
  PHOTO,
  VIDEO,
}

data class MediaItem(
  val id: Long,
  val displayName: String,
  val albumId: String,
  val albumName: String,
  val mimeType: String,
  val type: MediaType,
  val dateTakenMillis: Long,
  val width: Int,
  val height: Int,
  val sizeBytes: Long,
  val durationMillis: Long = 0L,
  val isFavorite: Boolean = false,
  val locationLabel: String? = null,
)

data class MediaPage(
  val items: List<MediaItem>,
  val totalCount: Int,
  val offset: Int,
  val limit: Int,
)

data class AlbumInfo(
  val id: String,
  val name: String,
  val count: Int,
  val coverItemId: Long = 0L,
)

data class MusicTrackInfo(
  val available: Boolean = false,
  val displayName: String = "",
  val mimeType: String = "",
  val sizeBytes: Long = 0L,
  val version: Long = 0L,
)

data class PlaybackStatusReport(
  val mediaId: Long = 0L,
  val displayName: String = "",
  val albumName: String = "",
  val isVideo: Boolean = false,
  val isPlaying: Boolean = false,
  val isSlideshow: Boolean = false,
  val index: Int = 0,
  val totalCount: Int = 0,
  val intervalSeconds: Int = 5,
  val transitionName: String = "FADE",
  val musicVolume: Float = 0.8f,
  val musicEnabled: Boolean = true,
)

enum class SlideshowOrder {
  CHRONOLOGICAL,
  RANDOM,
}

enum class SlideshowTransition {
  FADE,
  SLIDE,
  KEN_BURNS,
  CUBE,
  NONE,
}

enum class RemoteCommand {
  PLAY,
  PAUSE,
  PREV,
  NEXT,
  MEDIA_UPDATED,
  MUSIC_UPDATED,
  SET_SPEED,
  SET_TRANSITION,
  SET_MUSIC_VOLUME,
  SET_MUSIC_ENABLED,
  TOGGLE_METRICS,
  DISCONNECT,
}

data class RemoteCommandMessage(
  val command: RemoteCommand,
  val timestampMillis: Long = System.currentTimeMillis(),
  val intervalSeconds: Int? = null,
  val transitionName: String? = null,
  val musicVolume: Float? = null,
  val musicEnabled: Boolean? = null,
)

data class LoadMetrics(
  val label: String,
  val elapsedMs: Long,
  val bytes: Long,
  val fromCache: Boolean,
  val isThumbnail: Boolean,
  val resolutionLabel: String = "",
) {
  val throughputMbpsOrKbps: String
    get() {
      if (fromCache || bytes <= 0L) return "Cache RAM"
      val seconds = (elapsedMs.coerceAtLeast(1L)) / 1000.0
      val bytesPerSec = bytes / seconds
      val mbPerSec = bytesPerSec / (1024.0 * 1024.0)
      return if (mbPerSec >= 1.0) {
        String.format(java.util.Locale.FRANCE, "%.1f Mo/s", mbPerSec)
      } else {
        String.format(java.util.Locale.FRANCE, "%.0f Ko/s", bytesPerSec / 1024.0)
      }
    }
}

/**
 * Parseur HTTP Range RFC 7233 (plage unique `bytes=start-end`).
 */
data class ByteRange(val start: Long, val endInclusive: Long) {
  val length: Long get() = (endInclusive - start) + 1L
}

object HttpRangeParser {
  fun parse(rangeHeader: String?, totalLength: Long): ByteRange? {
    if (rangeHeader.isNullOrBlank() || totalLength <= 0L) return null
    val trimmed = rangeHeader.trim()
    if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
    val spec = trimmed.substring(6).substringBefore(',').trim()
    val dashIndex = spec.indexOf('-')
    if (dashIndex < 0) return null

    val startStr = spec.substring(0, dashIndex).trim()
    val endStr = spec.substring(dashIndex + 1).trim()

    return if (startStr.isEmpty() && endStr.isNotEmpty()) {
      // Suffixe : bytes=-500 (500 derniers octets)
      val suffix = endStr.toLongOrNull() ?: return null
      if (suffix <= 0L) return null
      val start = (totalLength - suffix).coerceAtLeast(0L)
      ByteRange(start, totalLength - 1L)
    } else if (startStr.isNotEmpty()) {
      val start = startStr.toLongOrNull() ?: return null
      if (start < 0L || start >= totalLength) return null
      val end = if (endStr.isEmpty()) {
        totalLength - 1L
      } else {
        (endStr.toLongOrNull() ?: return null).coerceAtMost(totalLength - 1L)
      }
      if (end < start) return null
      ByteRange(start, end)
    } else {
      null
    }
  }
}
