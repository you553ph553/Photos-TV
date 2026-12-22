package com.photocast.tv

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.ui.graphics.vector.ImageVector
import com.photocast.shared.media.MediaItem
import com.photocast.shared.media.MediaType
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class TvNavSection(
  val labelRes: Int,
  val icon: ImageVector,
  val testTag: String,
) {
  HOME(R.string.tv_nav_home, Icons.Rounded.Home, "tv_nav_home"),
  PHOTOS(R.string.tv_nav_photos, Icons.Rounded.PhotoLibrary, "tv_nav_photos"),
  VIDEOS(R.string.tv_nav_videos, Icons.Rounded.VideoLibrary, "tv_nav_videos"),
  ALBUMS(R.string.tv_nav_albums, Icons.Rounded.Folder, "tv_nav_albums"),
  FAVORITES(R.string.tv_nav_favorites, Icons.Rounded.Favorite, "tv_nav_favorites"),
  SEARCH(R.string.tv_nav_search, Icons.Rounded.Search, "tv_nav_search"),
  SLIDESHOW(R.string.tv_nav_slideshow, Icons.Rounded.Slideshow, "tv_nav_slideshow"),
  SETTINGS(R.string.tv_nav_settings, Icons.Rounded.Settings, "tv_nav_settings"),
}

enum class SearchFilter(val labelRes: Int, val testTag: String) {
  ALL(R.string.tv_search_filter_all, "tv_search_filter_all"),
  PHOTOS(R.string.tv_search_filter_photos, "tv_search_filter_photos"),
  VIDEOS(R.string.tv_search_filter_videos, "tv_search_filter_videos"),
  FAVORITES(R.string.tv_search_filter_favorites, "tv_search_filter_favorites"),
}

enum class GroupFilterKind {
  ALBUM,
  DATE,
  LOCATION,
}

data class MediaGroup(
  val key: String,
  val title: String,
  val items: List<MediaItem>,
  val coverItem: MediaItem,
  val kind: GroupFilterKind,
)

fun groupMediaByAlbum(items: List<MediaItem>): List<MediaGroup> =
  items
    .groupBy { it.albumId.ifBlank { it.albumName } }
    .mapNotNull { (albumKey, groupItems) ->
      val sorted = groupItems.sortedByDescending { it.dateTakenMillis }
      val cover = sorted.firstOrNull { it.type == MediaType.PHOTO } ?: sorted.firstOrNull() ?: return@mapNotNull null
      val title = cover.albumName.ifBlank { "Album" }
      MediaGroup(
        key = "album_$albumKey",
        title = title,
        items = sorted,
        coverItem = cover,
        kind = GroupFilterKind.ALBUM,
      )
    }
    .sortedByDescending { it.items.size }

fun groupMediaByDate(
  items: List<MediaItem>,
  todayLabel: String,
  thisWeekLabel: String,
  unknownDateLabel: String,
): List<MediaGroup> {
  val nowCal = Calendar.getInstance()
  val todayYear = nowCal.get(Calendar.YEAR)
  val todayDay = nowCal.get(Calendar.DAY_OF_YEAR)
  val sevenDaysAgo = nowCal.timeInMillis - 7L * 24L * 60L * 60L * 1000L
  val monthFormatter = SimpleDateFormat("LLLL yyyy", Locale.FRANCE)
  val bucketKeyFormatter = SimpleDateFormat("yyyy-MM", Locale.FRANCE)

  data class DateBucket(val key: String, val label: String, val sortOrder: Long)

  val buckets = LinkedHashMap<DateBucket, MutableList<MediaItem>>()
  for (item in items.sortedByDescending { it.dateTakenMillis }) {
    val ts = item.dateTakenMillis
    val bucket = if (ts <= 0L) {
      DateBucket("unknown", unknownDateLabel, 0L)
    } else {
      val itemCal = Calendar.getInstance().apply { timeInMillis = ts }
      val isToday = itemCal.get(Calendar.YEAR) == todayYear &&
        itemCal.get(Calendar.DAY_OF_YEAR) == todayDay
      when {
        isToday -> DateBucket("today", todayLabel, Long.MAX_VALUE)
        ts >= sevenDaysAgo -> DateBucket("week", thisWeekLabel, Long.MAX_VALUE - 1L)
        else -> {
          val rawMonth = monthFormatter.format(Date(ts))
          val pretty = rawMonth.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.FRANCE) else ch.toString()
          }
          val ymKey = bucketKeyFormatter.format(Date(ts))
          DateBucket("month_$ymKey", pretty, ts)
        }
      }
    }
    buckets.getOrPut(bucket) { mutableListOf() }.add(item)
  }

  return buckets.entries
    .sortedByDescending { it.key.sortOrder }
    .mapNotNull { (bucket, groupItems) ->
      val cover = groupItems.firstOrNull { it.type == MediaType.PHOTO } ?: groupItems.firstOrNull()
        ?: return@mapNotNull null
      MediaGroup(
        key = "date_${bucket.key}",
        title = bucket.label,
        items = groupItems,
        coverItem = cover,
        kind = GroupFilterKind.DATE,
      )
    }
}

fun groupMediaByLocation(items: List<MediaItem>): List<MediaGroup> =
  items
    .filter { !it.locationLabel.isNullOrBlank() }
    .groupBy { it.locationLabel!!.trim() }
    .mapNotNull { (loc, groupItems) ->
      val sorted = groupItems.sortedByDescending { it.dateTakenMillis }
      val cover = sorted.firstOrNull { it.type == MediaType.PHOTO } ?: sorted.firstOrNull()
        ?: return@mapNotNull null
      MediaGroup(
        key = "loc_$loc",
        title = loc,
        items = sorted,
        coverItem = cover,
        kind = GroupFilterKind.LOCATION,
      )
    }
    .sortedByDescending { it.items.size }

fun formatFrenchDate(millis: Long): String {
  if (millis <= 0L) return ""
  return SimpleDateFormat("d MMMM yyyy", Locale.FRANCE).format(Date(millis))
}

fun formatFrenchMonthYear(millis: Long): String {
  if (millis <= 0L) return ""
  return SimpleDateFormat("LLLL yyyy", Locale.FRANCE).format(Date(millis))
}

fun formatShortDuration(millis: Long): String {
  if (millis <= 0L) return ""
  val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
  val hours = totalSeconds / 3600L
  val minutes = (totalSeconds % 3600L) / 60L
  val seconds = totalSeconds % 60L
  return if (hours > 0L) {
    String.format(Locale.FRANCE, "%d:%02d:%02d", hours, minutes, seconds)
  } else {
    String.format(Locale.FRANCE, "%02d:%02d", minutes, seconds)
  }
}
