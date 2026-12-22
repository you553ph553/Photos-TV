package com.photocast.phone

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.photocast.phone.ui.theme.EmeraldStatus
import com.photocast.shared.media.AlbumInfo
import com.photocast.shared.media.MusicTrackInfo
import com.photocast.shared.media.PlaybackStatusReport
import com.photocast.shared.media.RemoteCommand
import com.photocast.shared.media.SlideshowTransition
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class PhoneConnectedTab(
  val labelRes: Int,
  val icon: ImageVector,
  val testTag: String,
) {
  REMOTE(R.string.tab_remote, Icons.Rounded.Slideshow, "phone_tab_remote"),
  ALBUMS(R.string.tab_albums, Icons.Rounded.PhotoLibrary, "phone_tab_albums"),
  SETTINGS(R.string.tab_settings, Icons.Rounded.Settings, "phone_tab_settings"),
}

private val SPEED_OPTIONS = listOf(3, 5, 10, 30)

private fun SlideshowTransition.phoneLabelRes(): Int = when (this) {
  SlideshowTransition.FADE -> R.string.transition_fade
  SlideshowTransition.SLIDE -> R.string.transition_slide
  SlideshowTransition.KEN_BURNS -> R.string.transition_ken_burns
  SlideshowTransition.CUBE -> R.string.transition_cube
  SlideshowTransition.NONE -> R.string.transition_none
}

@Composable
fun ConnectedDashboardContent(
  tvName: String,
  albums: List<AlbumInfo>,
  selectedAlbumIds: Set<String>,
  isPlayingRemote: Boolean,
  mediaServerStatus: MediaServerStatus,
  musicTrack: MusicTrackInfo,
  playbackStatus: PlaybackStatusReport,
  slideshowSpeedSeconds: Int,
  slideshowTransition: SlideshowTransition,
  musicVolume: Float,
  musicEnabled: Boolean,
  loadAlbumPreview: (String) -> Bitmap?,
  loadItemPreview: (Long, Boolean) -> Bitmap?,
  onRefreshAlbums: () -> Unit,
  onToggleAlbum: (String) -> Unit,
  onSelectMusic: (Uri) -> Unit,
  onClearMusic: () -> Unit,
  onSetSpeed: (Int) -> Unit,
  onSetTransition: (SlideshowTransition) -> Unit,
  onSetMusicVolume: (Float) -> Unit,
  onSetMusicEnabled: (Boolean) -> Unit,
  onOpenJournal: () -> Unit,
  onRetryMediaHandshake: () -> Unit,
  onSendCommand: (RemoteCommand) -> Unit,
  onDisconnect: () -> Unit,
) {
  val context = LocalContext.current
  var activeTab by rememberSaveable { mutableStateOf(PhoneConnectedTab.REMOTE) }

  val mediaPermissions = remember {
    when {
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        Manifest.permission.POST_NOTIFICATIONS,
      )
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.POST_NOTIFICATIONS,
      )
      else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
  }

  var permVersion by remember { mutableStateOf(0) }
  var autoPrompted by rememberSaveable(tvName) { mutableStateOf(false) }
  var initialAlbumsLoaded by rememberSaveable(tvName) { mutableStateOf(false) }

  val hasFullAccess = remember(permVersion) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED
    }
  }
  val hasPartialAccess = remember(permVersion) {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
      !hasFullAccess &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
      PackageManager.PERMISSION_GRANTED
  }

  val permLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions(),
  ) {
    permVersion += 1
  }

  val musicPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) onSelectMusic(uri)
  }

  LaunchedEffect(hasFullAccess, hasPartialAccess, initialAlbumsLoaded) {
    if (hasFullAccess || hasPartialAccess) {
      if (!initialAlbumsLoaded) {
        initialAlbumsLoaded = true
        onRefreshAlbums()
      }
    } else if (!autoPrompted) {
      autoPrompted = true
      permLauncher.launch(mediaPermissions)
    }
  }

  Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    // En-tête de session compact
    Surface(
      shape = MaterialTheme.shapes.medium,
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, EmeraldStatus.copy(alpha = 0.45f)),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.CheckCircle,
          contentDescription = null,
          tint = EmeraldStatus,
          modifier = Modifier.size(26.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(id = R.string.state_connected_subtitle, tvName),
            style = MaterialTheme.typography.titleMedium,
            color = EmeraldStatus,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          when (mediaServerStatus) {
            is MediaServerStatus.Running -> Text(
              text = stringResource(id = R.string.server_status_running, mediaServerStatus.port),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            is MediaServerStatus.Starting -> Text(
              text = stringResource(id = R.string.server_status_starting),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.secondary,
            )
            is MediaServerStatus.Error -> Text(
              text = stringResource(id = R.string.server_status_error, mediaServerStatus.message),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.tertiary,
              maxLines = 2,
            )
            is MediaServerStatus.Idle -> Unit
          }
        }
        IconButton(
          onClick = onDisconnect,
          modifier = Modifier.testTag("disconnect_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.LinkOff,
            contentDescription = stringResource(id = R.string.action_disconnect),
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(22.dp),
          )
        }
      }
    }

    // Barre d'onglets segmentée premium (Télécommande / Albums / Réglages)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(16.dp))
        .background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
        .padding(4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      PhoneConnectedTab.entries.forEach { tab ->
        val selected = tab == activeTab
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
              if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
            )
            .clickable { activeTab = tab }
            .padding(horizontal = 6.dp)
            .testTag(tab.testTag),
        ) {
          Icon(
            imageVector = tab.icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = stringResource(id = tab.labelRes),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }

    AnimatedContent(
      targetState = activeTab,
      transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
      label = "phone_connected_tab",
    ) { tab ->
      when (tab) {
        PhoneConnectedTab.REMOTE -> RemoteTabContent(
          playbackStatus = playbackStatus,
          isPlayingRemote = isPlayingRemote,
          slideshowSpeedSeconds = slideshowSpeedSeconds,
          slideshowTransition = slideshowTransition,
          musicTrack = musicTrack,
          musicVolume = musicVolume,
          musicEnabled = musicEnabled,
          loadItemPreview = loadItemPreview,
          onSendCommand = onSendCommand,
          onSetSpeed = onSetSpeed,
          onSetTransition = onSetTransition,
          onSetMusicVolume = onSetMusicVolume,
          onSetMusicEnabled = onSetMusicEnabled,
          onPickMusic = { musicPickerLauncher.launch(arrayOf("audio/*")) },
          onClearMusic = onClearMusic,
        )

        PhoneConnectedTab.ALBUMS -> AlbumsTabContent(
          hasFullAccess = hasFullAccess,
          hasPartialAccess = hasPartialAccess,
          albums = albums,
          selectedAlbumIds = selectedAlbumIds,
          loadAlbumPreview = loadAlbumPreview,
          onRequestPermissions = { permLauncher.launch(mediaPermissions) },
          onRefreshAlbums = onRefreshAlbums,
          onToggleAlbum = onToggleAlbum,
        )

        PhoneConnectedTab.SETTINGS -> SettingsTabContent(
          tvName = tvName,
          mediaServerStatus = mediaServerStatus,
          onRetryMediaHandshake = onRetryMediaHandshake,
          onToggleMetrics = { onSendCommand(RemoteCommand.TOGGLE_METRICS) },
          onOpenJournal = onOpenJournal,
          onDisconnect = onDisconnect,
        )
      }
    }
  }
}

@Composable
private fun RemoteTabContent(
  playbackStatus: PlaybackStatusReport,
  isPlayingRemote: Boolean,
  slideshowSpeedSeconds: Int,
  slideshowTransition: SlideshowTransition,
  musicTrack: MusicTrackInfo,
  musicVolume: Float,
  musicEnabled: Boolean,
  loadItemPreview: (Long, Boolean) -> Bitmap?,
  onSendCommand: (RemoteCommand) -> Unit,
  onSetSpeed: (Int) -> Unit,
  onSetTransition: (SlideshowTransition) -> Unit,
  onSetMusicVolume: (Float) -> Unit,
  onSetMusicEnabled: (Boolean) -> Unit,
  onPickMusic: () -> Unit,
  onClearMusic: () -> Unit,
) {
  var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(playbackStatus.mediaId, playbackStatus.isVideo) {
    previewBitmap = if (playbackStatus.mediaId > 0L) {
      withContext(Dispatchers.IO) {
        loadItemPreview(playbackStatus.mediaId, playbackStatus.isVideo)
      }
    } else {
      null
    }
  }

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    // 1) Miniature en cours + badges
    Card(
      shape = MaterialTheme.shapes.large,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("remote_now_playing_card"),
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(16f / 9f)
          .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
      ) {
        Crossfade(
          targetState = previewBitmap,
          animationSpec = tween(300),
          label = "remote_thumb_crossfade",
          modifier = Modifier.fillMaxSize(),
        ) { bmp ->
          if (bmp != null) {
            Image(
              bitmap = bmp.asImageBitmap(),
              contentDescription = playbackStatus.displayName,
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize(),
            )
          } else {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.padding(24.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Tv,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier.size(40.dp),
              )
              Text(
                text = stringResource(id = R.string.remote_now_playing_idle),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = stringResource(id = R.string.remote_now_playing_idle_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
              )
            }
          }
        }

        if (playbackStatus.mediaId > 0L) {
          Box(
            modifier = Modifier
              .align(Alignment.BottomStart)
              .fillMaxWidth()
              .background(
                Brush.verticalGradient(
                  colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)),
                )
              )
              .padding(horizontal = 14.dp, vertical = 10.dp),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                val badgeText = when {
                  playbackStatus.isVideo -> stringResource(id = R.string.remote_badge_video)
                  playbackStatus.isSlideshow -> stringResource(id = R.string.remote_badge_slideshow)
                  else -> stringResource(id = R.string.remote_badge_photo)
                }
                Box(
                  modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                  Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                  )
                }
                if (playbackStatus.totalCount > 0) {
                  Text(
                    text = "${playbackStatus.index + 1} / ${playbackStatus.totalCount}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.88f),
                  )
                }
              }
              Text(
                text = playbackStatus.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (playbackStatus.albumName.isNotBlank()) {
                Text(
                  text = playbackStatus.albumName,
                  style = MaterialTheme.typography.bodyMedium,
                  color = Color.White.copy(alpha = 0.78f),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }
    }

    // 2) Commandes de transport : Précédent / Lecture-Pause / Suivant
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceEvenly,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        onClick = { onSendCommand(RemoteCommand.PREV) },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
          .size(58.dp)
          .testTag("remote_prev_button"),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.SkipPrevious,
            contentDescription = stringResource(id = R.string.action_prev),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(30.dp),
          )
        }
      }

      Button(
        onClick = {
          onSendCommand(if (isPlayingRemote) RemoteCommand.PAUSE else RemoteCommand.PLAY)
        },
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier
          .size(72.dp)
          .testTag("remote_play_pause_button"),
      ) {
        Icon(
          imageVector = if (isPlayingRemote) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
          contentDescription = stringResource(id = R.string.action_play_pause),
          modifier = Modifier.size(36.dp),
        )
      }

      Surface(
        onClick = { onSendCommand(RemoteCommand.NEXT) },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
          .size(58.dp)
          .testTag("remote_next_button"),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = stringResource(id = R.string.action_next),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(30.dp),
          )
        }
      }
    }

    // 3) Vitesse & Transition
    Card(
      shape = MaterialTheme.shapes.medium,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = stringResource(id = R.string.remote_speed_label),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          SPEED_OPTIONS.forEach { sec ->
            val selected = slideshowSpeedSeconds == sec
            FilterChip(
              selected = selected,
              onClick = { onSetSpeed(sec) },
              label = { Text(stringResource(id = R.string.remote_speed_seconds, sec)) },
              colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                selectedLabelColor = MaterialTheme.colorScheme.primary,
              ),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("remote_speed_$sec"),
            )
          }
        }

        Text(
          text = stringResource(id = R.string.remote_transition_label),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(SlideshowTransition.entries) { transition ->
            val selected = slideshowTransition == transition
            FilterChip(
              selected = selected,
              onClick = { onSetTransition(transition) },
              label = { Text(stringResource(id = transition.phoneLabelRes())) },
              colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                selectedLabelColor = MaterialTheme.colorScheme.primary,
              ),
              modifier = Modifier
                .height(48.dp)
                .testTag("remote_transition_${transition.name.lowercase()}"),
            )
          }
        }
      }
    }

    // 4) Musique & Volume en direct
    Card(
      shape = MaterialTheme.shapes.medium,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.MusicNote,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(20.dp),
            )
            Text(
              text = stringResource(id = R.string.section_music),
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
          if (musicTrack.available) {
            IconButton(
              onClick = { onSetMusicEnabled(!musicEnabled) },
              modifier = Modifier.testTag("remote_music_mute_button"),
            ) {
              Icon(
                imageVector = if (musicEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                contentDescription = stringResource(
                  id = if (musicEnabled) R.string.remote_music_mute else R.string.remote_music_unmute,
                ),
                tint = if (musicEnabled) EmeraldStatus else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
              )
            }
          }
        }

        if (musicTrack.available) {
          Text(
            text = musicTrack.displayName,
            style = MaterialTheme.typography.bodyMedium,
            color = EmeraldStatus,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = stringResource(id = R.string.remote_music_volume),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = stringResource(
                id = R.string.remote_volume_percent,
                if (musicEnabled) (musicVolume * 100f).roundToInt() else 0,
              ),
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Slider(
            value = if (musicEnabled) musicVolume else 0f,
            onValueChange = { value ->
              if (!musicEnabled && value > 0f) onSetMusicEnabled(true)
              onSetMusicVolume(value)
            },
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
              thumbColor = MaterialTheme.colorScheme.primary,
              activeTrackColor = MaterialTheme.colorScheme.primary,
              inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
            modifier = Modifier.testTag("remote_music_volume_slider"),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            OutlinedButton(
              onClick = onPickMusic,
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("change_music_button"),
            ) {
              Text(text = stringResource(id = R.string.action_change_music), style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
              onClick = onClearMusic,
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier
                .height(48.dp)
                .testTag("remove_music_button"),
            ) {
              Icon(imageVector = Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(id = R.string.action_remove_music), style = MaterialTheme.typography.labelLarge)
            }
          }
        } else {
          Text(
            text = stringResource(id = R.string.music_none_selected),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedButton(
            onClick = onPickMusic,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("pick_music_button"),
          ) {
            Icon(imageVector = Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(id = R.string.action_pick_music), style = MaterialTheme.typography.labelLarge)
          }
        }
      }
    }
  }
}

@Composable
private fun AlbumsTabContent(
  hasFullAccess: Boolean,
  hasPartialAccess: Boolean,
  albums: List<AlbumInfo>,
  selectedAlbumIds: Set<String>,
  loadAlbumPreview: (String) -> Bitmap?,
  onRequestPermissions: () -> Unit,
  onRefreshAlbums: () -> Unit,
  onToggleAlbum: (String) -> Unit,
) {
  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(id = R.string.section_shared_albums),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(id = R.string.albums_shared_count, selectedAlbumIds.size),
            style = MaterialTheme.typography.bodyMedium,
            color = if (selectedAlbumIds.isNotEmpty()) EmeraldStatus else MaterialTheme.colorScheme.secondary,
          )
        }
        if (hasFullAccess || hasPartialAccess) {
          IconButton(onClick = onRefreshAlbums) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = stringResource(id = R.string.action_retry),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(22.dp),
            )
          }
        }
      }

      if (!hasFullAccess && !hasPartialAccess) {
        Text(
          text = stringResource(id = R.string.media_permission_denied_hint),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.tertiary,
        )
        Button(
          onClick = onRequestPermissions,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("grant_media_button"),
        ) {
          Text(text = stringResource(id = R.string.action_grant_media), style = MaterialTheme.typography.labelLarge)
        }
      } else {
        if (hasPartialAccess) {
          Text(
            text = stringResource(id = R.string.media_partial_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary,
          )
          OutlinedButton(
            onClick = onRequestPermissions,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
          ) {
            Text(text = stringResource(id = R.string.action_add_more_media), style = MaterialTheme.typography.labelLarge)
          }
        }

        if (albums.isEmpty()) {
          Text(
            text = stringResource(id = R.string.albums_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          if (selectedAlbumIds.isEmpty()) {
            Text(
              text = stringResource(id = R.string.albums_select_prompt),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.secondary,
            )
          }
          albums.forEach { album ->
            val checked = selectedAlbumIds.contains(album.id)
            AlbumPreviewRow(
              album = album,
              checked = checked,
              loadAlbumPreview = loadAlbumPreview,
              onToggle = { onToggleAlbum(album.id) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun AlbumPreviewRow(
  album: AlbumInfo,
  checked: Boolean,
  loadAlbumPreview: (String) -> Bitmap?,
  onToggle: () -> Unit,
) {
  var thumb by remember(album.id, album.coverItemId) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(album.id, album.coverItemId) {
    thumb = withContext(Dispatchers.IO) { loadAlbumPreview(album.id) }
  }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .background(
        if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
      )
      .border(
        width = 1.dp,
        color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
        else Color.Transparent,
        shape = RoundedCornerShape(14.dp),
      )
      .clickable(onClick = onToggle)
      .padding(horizontal = 10.dp, vertical = 8.dp)
      .testTag("album_row_${album.id}"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(
      modifier = Modifier
        .size(56.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center,
    ) {
      val bmp = thumb
      if (bmp != null) {
        Image(
          bitmap = bmp.asImageBitmap(),
          contentDescription = album.name,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        Icon(
          imageVector = Icons.Rounded.Folder,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(26.dp),
        )
      }
    }

    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = album.name,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = stringResource(id = R.string.album_item_count, album.count),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    Checkbox(
      checked = checked,
      onCheckedChange = null,
    )
  }
}

@Composable
private fun SettingsTabContent(
  tvName: String,
  mediaServerStatus: MediaServerStatus,
  onRetryMediaHandshake: () -> Unit,
  onToggleMetrics: () -> Unit,
  onOpenJournal: () -> Unit,
  onDisconnect: () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Card(
      shape = MaterialTheme.shapes.medium,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, EmeraldStatus.copy(alpha = 0.4f)),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.VerifiedUser,
            contentDescription = null,
            tint = EmeraldStatus,
            modifier = Modifier.size(22.dp),
          )
          Text(
            text = stringResource(id = R.string.settings_security_title),
            style = MaterialTheme.typography.titleMedium,
            color = EmeraldStatus,
          )
        }
        Text(
          text = stringResource(id = R.string.state_connected_subtitle, tvName),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = stringResource(id = R.string.settings_security_detail),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = stringResource(id = R.string.settings_cache_note),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.secondary,
        )
      }
    }

    if (mediaServerStatus is MediaServerStatus.Error) {
      Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.ErrorOutline,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = stringResource(id = R.string.server_status_error, mediaServerStatus.message),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
          OutlinedButton(
            onClick = onRetryMediaHandshake,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("retry_media_server_button"),
          ) {
            Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(id = R.string.action_retry), style = MaterialTheme.typography.labelLarge)
          }
        }
      }
    } else if (mediaServerStatus is MediaServerStatus.Starting) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(horizontal = 4.dp),
      ) {
        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        Text(
          text = stringResource(id = R.string.server_status_starting),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.secondary,
        )
      }
    }

    PhoneUpdateCard()

    Card(
      shape = MaterialTheme.shapes.medium,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = stringResource(id = R.string.settings_diagnostics_title),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        OutlinedButton(
          onClick = onToggleMetrics,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("remote_toggle_metrics_button"),
        ) {
          Icon(imageVector = Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text(text = stringResource(id = R.string.action_toggle_metrics), style = MaterialTheme.typography.labelLarge)
        }
        OutlinedButton(
          onClick = onOpenJournal,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("settings_journal_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(text = stringResource(id = R.string.action_journal), style = MaterialTheme.typography.labelLarge)
        }
        Button(
          onClick = onDisconnect,
          shape = RoundedCornerShape(10.dp),
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
            contentColor = MaterialTheme.colorScheme.tertiary,
          ),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("settings_disconnect_button"),
        ) {
          Icon(imageVector = Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text(text = stringResource(id = R.string.action_disconnect), style = MaterialTheme.typography.labelLarge)
        }
      }
    }
  }
}
