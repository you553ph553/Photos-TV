package com.photocast.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.photocast.shared.media.MediaItem
import com.photocast.shared.media.MediaType
import com.photocast.shared.media.MusicTrackInfo
import com.photocast.shared.media.SlideshowOrder
import com.photocast.shared.media.SlideshowTransition
import com.photocast.tv.ui.theme.TvEmerald
import com.photocast.tv.ui.theme.TvGlassSurface

val SLIDESHOW_DURATION_OPTIONS = listOf(3, 5, 10, 30)

data class TvSlideshowConfig(
  val intervalSeconds: Int = 5,
  val order: SlideshowOrder = SlideshowOrder.CHRONOLOGICAL,
  val loop: Boolean = true,
  val transition: SlideshowTransition = SlideshowTransition.FADE,
  val musicEnabled: Boolean = true,
  val includeVideos: Boolean = false,
  val selectedAlbumIds: Set<String> = emptySet(), // vide = tous les albums
  val selectedDateKeys: Set<String> = emptySet(), // vide = toutes les dates
)

fun SlideshowTransition.labelRes(): Int = when (this) {
  SlideshowTransition.FADE -> R.string.tv_ss_transition_fade
  SlideshowTransition.SLIDE -> R.string.tv_ss_transition_slide
  SlideshowTransition.KEN_BURNS -> R.string.tv_ss_transition_ken_burns
  SlideshowTransition.CUBE -> R.string.tv_ss_transition_cube
  SlideshowTransition.NONE -> R.string.tv_ss_transition_none
}

/**
 * Filtre et ordonne les médias selon la configuration réelle du diaporama.
 */
fun buildSlideshowPlaylist(
  items: List<MediaItem>,
  config: TvSlideshowConfig,
  todayLabel: String,
  thisWeekLabel: String,
  unknownDateLabel: String,
): List<MediaItem> {
  val dateGroups = groupMediaByDate(items, todayLabel, thisWeekLabel, unknownDateLabel)
  val allowedIdsByDate: Set<Long>? = if (config.selectedDateKeys.isEmpty()) {
    null
  } else {
    dateGroups
      .filter { config.selectedDateKeys.contains(it.key) }
      .flatMap { group -> group.items.map { it.id } }
      .toSet()
  }

  val filtered = items.filter { item ->
    val typeOk = config.includeVideos || item.type == MediaType.PHOTO
    val albumOk = config.selectedAlbumIds.isEmpty() || config.selectedAlbumIds.contains(item.albumId)
    val dateOk = allowedIdsByDate == null || allowedIdsByDate.contains(item.id)
    typeOk && albumOk && dateOk
  }

  return when (config.order) {
    SlideshowOrder.CHRONOLOGICAL -> filtered.sortedByDescending { it.dateTakenMillis }
    SlideshowOrder.RANDOM -> filtered.shuffled()
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSlideshowSettingsSection(
  items: List<MediaItem>,
  config: TvSlideshowConfig,
  musicInfo: MusicTrackInfo,
  onUpdateConfig: (TvSlideshowConfig) -> Unit,
  onStartSlideshow: () -> Unit,
) {
  val todayLabel = stringResource(id = R.string.tv_group_today)
  val weekLabel = stringResource(id = R.string.tv_group_this_week)
  val unknownDateLabel = stringResource(id = R.string.tv_group_unknown_date)

  val albumGroups = remember(items) { groupMediaByAlbum(items) }
  val dateGroups = remember(items, todayLabel, weekLabel, unknownDateLabel) {
    groupMediaByDate(items, todayLabel, weekLabel, unknownDateLabel)
  }
  val matchingCount = remember(items, config, todayLabel, weekLabel, unknownDateLabel) {
    buildSlideshowPlaylist(
      items = items,
      config = config.copy(order = SlideshowOrder.CHRONOLOGICAL),
      todayLabel = todayLabel,
      thisWeekLabel = weekLabel,
      unknownDateLabel = unknownDateLabel,
    ).size
  }

  LazyColumn(
    contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp, end = 40.dp),
    verticalArrangement = Arrangement.spacedBy(18.dp),
    modifier = Modifier
      .fillMaxSize()
      .testTag("tv_slideshow_settings_screen"),
  ) {
    // En-tête de lancement
    item(key = "ss_launch_bar") {
      Surface(
        colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
        shape = RoundedCornerShape(22.dp),
        border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 18.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = stringResource(id = R.string.tv_ss_subtitle, matchingCount),
              style = MaterialTheme.typography.titleMedium,
              color = if (matchingCount > 0) TvEmerald else MaterialTheme.colorScheme.tertiary,
            )
            Text(
              text = if (matchingCount > 0) {
                "${config.intervalSeconds} s  •  ${stringResource(id = config.transition.labelRes())}  •  ${
                  stringResource(
                    id = if (config.order == SlideshowOrder.RANDOM) R.string.tv_ss_order_random else R.string.tv_ss_order_chrono,
                  )
                }"
              } else {
                stringResource(id = R.string.tv_ss_empty_selection)
              },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Spacer(modifier = Modifier.width(16.dp))

          Button(
            onClick = onStartSlideshow,
            enabled = matchingCount > 0,
            colors = ButtonDefaults.colors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
              focusedContainerColor = MaterialTheme.colorScheme.onBackground,
              focusedContentColor = MaterialTheme.colorScheme.background,
            ),
            modifier = Modifier.testTag("tv_ss_launch_button"),
          ) {
            Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(id = R.string.tv_ss_launch), style = MaterialTheme.typography.labelLarge)
          }
        }
      }
    }

    // Durée par photo
    item(key = "ss_duration") {
      OptionRowBlock(
        title = stringResource(id = R.string.tv_ss_duration_label),
        icon = Icons.Rounded.Timer,
      ) {
        SLIDESHOW_DURATION_OPTIONS.forEach { sec ->
          OptionChip(
            label = stringResource(id = R.string.tv_ss_seconds, sec),
            selected = config.intervalSeconds == sec,
            onClick = { onUpdateConfig(config.copy(intervalSeconds = sec)) },
            testTag = "tv_ss_duration_$sec",
          )
        }
      }
    }

    // Transition
    item(key = "ss_transition") {
      OptionRowBlock(
        title = stringResource(id = R.string.tv_ss_transition_label),
        icon = Icons.Rounded.AutoAwesomeMotion,
      ) {
        SlideshowTransition.entries.forEach { transition ->
          OptionChip(
            label = stringResource(id = transition.labelRes()),
            selected = config.transition == transition,
            onClick = { onUpdateConfig(config.copy(transition = transition)) },
            testTag = "tv_ss_transition_${transition.name.lowercase()}",
          )
        }
      }
    }

    // Ordre / Boucle / Vidéos
    item(key = "ss_playback") {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OptionHeader(stringResource(id = R.string.tv_ss_order_label), Icons.Rounded.Shuffle)
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OptionChip(
              label = stringResource(id = R.string.tv_ss_order_chrono),
              selected = config.order == SlideshowOrder.CHRONOLOGICAL,
              onClick = { onUpdateConfig(config.copy(order = SlideshowOrder.CHRONOLOGICAL)) },
              testTag = "tv_ss_order_chrono",
            )
            OptionChip(
              label = stringResource(id = R.string.tv_ss_order_random),
              selected = config.order == SlideshowOrder.RANDOM,
              onClick = { onUpdateConfig(config.copy(order = SlideshowOrder.RANDOM)) },
              testTag = "tv_ss_order_random",
            )
          }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OptionHeader(stringResource(id = R.string.tv_ss_loop_label), Icons.Rounded.Loop)
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OptionChip(
              label = stringResource(id = R.string.tv_ss_on),
              selected = config.loop,
              onClick = { onUpdateConfig(config.copy(loop = true)) },
              testTag = "tv_ss_loop_on",
            )
            OptionChip(
              label = stringResource(id = R.string.tv_ss_off),
              selected = !config.loop,
              onClick = { onUpdateConfig(config.copy(loop = false)) },
              testTag = "tv_ss_loop_off",
            )
          }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OptionHeader(stringResource(id = R.string.tv_ss_videos_label), Icons.Rounded.VideoLibrary)
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OptionChip(
              label = stringResource(id = R.string.tv_ss_yes),
              selected = config.includeVideos,
              onClick = { onUpdateConfig(config.copy(includeVideos = true)) },
              testTag = "tv_ss_videos_yes",
            )
            OptionChip(
              label = stringResource(id = R.string.tv_ss_no),
              selected = !config.includeVideos,
              onClick = { onUpdateConfig(config.copy(includeVideos = false)) },
              testTag = "tv_ss_videos_no",
            )
          }
        }
      }
    }

    // Musique choisie sur le téléphone
    item(key = "ss_music") {
      Surface(
        colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
        shape = RoundedCornerShape(18.dp),
        border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.border.copy(alpha = 0.6f))),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = if (config.musicEnabled && musicInfo.available) Icons.Rounded.MusicNote else Icons.Rounded.MusicOff,
              contentDescription = null,
              tint = if (musicInfo.available && config.musicEnabled) TvEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(24.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = stringResource(id = R.string.tv_ss_music_label),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
              )
              Text(
                text = if (musicInfo.available) {
                  stringResource(id = R.string.tv_ss_music_ready, musicInfo.displayName)
                } else {
                  stringResource(id = R.string.tv_ss_music_none)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (musicInfo.available) TvEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          if (musicInfo.available) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              OptionChip(
                label = stringResource(id = R.string.tv_ss_on),
                selected = config.musicEnabled,
                onClick = { onUpdateConfig(config.copy(musicEnabled = true)) },
                testTag = "tv_ss_music_on",
              )
              OptionChip(
                label = stringResource(id = R.string.tv_ss_off),
                selected = !config.musicEnabled,
                onClick = { onUpdateConfig(config.copy(musicEnabled = false)) },
                testTag = "tv_ss_music_off",
              )
            }
          }
        }
      }
    }

    // Choix des albums à inclure
    item(key = "ss_albums") {
      OptionHeader(stringResource(id = R.string.tv_ss_albums_label), Icons.Rounded.Folder)
      LazyRow(
        contentPadding = PaddingValues(top = 10.dp, end = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        item(key = "albums_all") {
          OptionChip(
            label = stringResource(id = R.string.tv_ss_all_albums),
            selected = config.selectedAlbumIds.isEmpty(),
            onClick = { onUpdateConfig(config.copy(selectedAlbumIds = emptySet())) },
            testTag = "tv_ss_albums_all",
          )
        }
        items(albumGroups, key = { it.key }) { group ->
          val albumId = group.coverItem.albumId
          val selected = config.selectedAlbumIds.contains(albumId)
          OptionChip(
            label = "${group.title} (${group.items.size})",
            selected = selected,
            onClick = {
              val next = if (selected) {
                config.selectedAlbumIds - albumId
              } else {
                config.selectedAlbumIds + albumId
              }
              onUpdateConfig(config.copy(selectedAlbumIds = next))
            },
            testTag = "tv_ss_album_$albumId",
          )
        }
      }
    }

    // Choix des dates à inclure
    item(key = "ss_dates") {
      OptionHeader(stringResource(id = R.string.tv_ss_dates_label), Icons.Rounded.CalendarMonth)
      LazyRow(
        contentPadding = PaddingValues(top = 10.dp, end = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        item(key = "dates_all") {
          OptionChip(
            label = stringResource(id = R.string.tv_ss_all_dates),
            selected = config.selectedDateKeys.isEmpty(),
            onClick = { onUpdateConfig(config.copy(selectedDateKeys = emptySet())) },
            testTag = "tv_ss_dates_all",
          )
        }
        items(dateGroups, key = { it.key }) { group ->
          val selected = config.selectedDateKeys.contains(group.key)
          OptionChip(
            label = "${group.title} (${group.items.size})",
            selected = selected,
            onClick = {
              val next = if (selected) {
                config.selectedDateKeys - group.key
              } else {
                config.selectedDateKeys + group.key
              }
              onUpdateConfig(config.copy(selectedDateKeys = next))
            },
            testTag = "tv_ss_date_${group.key}",
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun OptionHeader(title: String, icon: ImageVector) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.primary,
      modifier = Modifier.size(20.dp),
    )
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onBackground,
    )
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun OptionRowBlock(
  title: String,
  icon: ImageVector,
  content: @Composable () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    OptionHeader(title, icon)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      content()
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun OptionChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  testTag: String,
) {
  Button(
    onClick = onClick,
    colors = ButtonDefaults.colors(
      containerColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
      } else {
        TvGlassSurface
      },
      contentColor = if (selected) {
        MaterialTheme.colorScheme.primary
      } else {
        MaterialTheme.colorScheme.onBackground
      },
      focusedContainerColor = MaterialTheme.colorScheme.primary,
      focusedContentColor = MaterialTheme.colorScheme.onPrimary,
    ),
    border = ButtonDefaults.border(
      border = Border(
        BorderStroke(
          width = if (selected) 1.5.dp else 1.dp,
          color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
          } else {
            MaterialTheme.colorScheme.border.copy(alpha = 0.55f)
          },
        )
      ),
    ),
    modifier = Modifier.testTag(testTag),
  ) {
    Box(
      modifier = Modifier
        .clip(RoundedCornerShape(8.dp))
        .background(androidx.compose.ui.graphics.Color.Transparent),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      )
    }
  }
}
