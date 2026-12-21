package com.photocast.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.photocast.shared.PhotoCastConstants
import com.photocast.shared.media.LoadMetrics
import com.photocast.shared.media.MediaItem
import com.photocast.shared.media.MediaType
import com.photocast.shared.media.PhotoPrefetcher
import com.photocast.shared.media.RemoteCommand
import com.photocast.shared.media.TvMediaClient
import com.photocast.tv.ui.theme.TvEmerald
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvConnectedMediaScreen(
  phoneName: String,
  mediaClient: TvMediaClient,
  onOpenJournal: () -> Unit,
  onFullscreenChanged: (Boolean) -> Unit,
  onDisconnect: () -> Unit,
) {
  val context = LocalContext.current
  val displayMetrics = context.resources.displayMetrics
  val tvWidth = displayMetrics.widthPixels.coerceIn(640, PhotoCastConstants.MAX_PHOTO_DIMENSION_PX)
  val tvHeight = displayMetrics.heightPixels.coerceIn(360, PhotoCastConstants.MAX_PHOTO_DIMENSION_PX)

  val scope = rememberCoroutineScope()
  val prefetcher = remember(mediaClient) { PhotoPrefetcher(mediaClient, scope) }

  var items by remember(mediaClient) { mutableStateOf<List<MediaItem>>(emptyList()) }
  var isLoadingList by remember(mediaClient) { mutableStateOf(true) }
  var listError by remember(mediaClient) { mutableStateOf<String?>(null) }
  var selectedIndex by remember(mediaClient) { mutableIntStateOf(-1) }
  var showMetrics by remember { mutableStateOf(false) }
  var refreshTrigger by remember { mutableIntStateOf(0) }
  var remotePlaybackSignal by remember { mutableStateOf<Pair<Int, RemotePlaybackAction>?>(null) }
  var remoteSignalCounter by remember { mutableIntStateOf(0) }

  val isFullscreen = selectedIndex in items.indices
  DisposableEffect(isFullscreen) {
    onFullscreenChanged(isFullscreen)
    onDispose {
      if (isFullscreen) onFullscreenChanged(false)
    }
  }

  val latestMetrics by mediaClient.latestMetrics.collectAsStateWithLifecycle()

  // Connexion WebSocket TLS pour les commandes temps réel depuis le téléphone
  DisposableEffect(mediaClient) {
    mediaClient.connectCommandsWebSocket { cmd ->
      scope.launch(Dispatchers.Main) {
        when (cmd) {
          RemoteCommand.NEXT -> if (items.isNotEmpty()) {
            selectedIndex = if (selectedIndex < 0) 0 else (selectedIndex + 1) % items.size
          }
          RemoteCommand.PREV -> if (items.isNotEmpty()) {
            selectedIndex = if (selectedIndex < 0) 0 else (selectedIndex - 1 + items.size) % items.size
          }
          RemoteCommand.MEDIA_UPDATED -> refreshTrigger += 1
          RemoteCommand.TOGGLE_METRICS -> showMetrics = !showMetrics
          RemoteCommand.DISCONNECT -> onDisconnect()
          RemoteCommand.PLAY -> {
            if (selectedIndex < 0 && items.isNotEmpty()) {
              selectedIndex = 0
            } else {
              remoteSignalCounter += 1
              remotePlaybackSignal = remoteSignalCounter to RemotePlaybackAction.PLAY
            }
          }
          RemoteCommand.PAUSE -> {
            remoteSignalCounter += 1
            remotePlaybackSignal = remoteSignalCounter to RemotePlaybackAction.PAUSE
          }
        }
      }
    }
    onDispose {
      prefetcher.cancelAll()
    }
  }

  LaunchedEffect(mediaClient, refreshTrigger) {
    isLoadingList = true
    listError = null
    runCatching {
      mediaClient.fetchMediaPage(offset = 0, limit = 120)
    }.onSuccess { page ->
      items = page.items
      if (selectedIndex !in page.items.indices) {
        selectedIndex = -1
      }
    }.onFailure { err ->
      listError = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
    }
    isLoadingList = false
  }

  Box(modifier = Modifier.fillMaxSize()) {
    if (selectedIndex in items.indices) {
      BackHandler {
        prefetcher.cancelAll()
        selectedIndex = -1
      }
      val activeItem = items[selectedIndex]
      if (activeItem.type == MediaType.VIDEO) {
        TvFullscreenVideoPlayer(
          item = activeItem,
          currentIndex = selectedIndex,
          totalCount = items.size,
          mediaClient = mediaClient,
          remotePlaybackSignal = remotePlaybackSignal,
          onPreviousItem = {
            if (selectedIndex > 0) selectedIndex -= 1
          },
          onNextItem = {
            if (selectedIndex < items.lastIndex) selectedIndex += 1
          },
          onClose = {
            prefetcher.cancelAll()
            selectedIndex = -1
          },
        )
      } else {
        TvFullscreenPhotoViewer(
          items = items,
          currentIndex = selectedIndex,
          mediaClient = mediaClient,
          prefetcher = prefetcher,
          tvWidth = tvWidth,
          tvHeight = tvHeight,
          onChangeIndex = { next -> selectedIndex = next },
          onClose = {
            prefetcher.cancelAll()
            selectedIndex = -1
          },
        )
      }
    } else {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 40.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column {
            Text(
              text = stringResource(id = R.string.tv_connected_title),
              style = MaterialTheme.typography.headlineSmall,
              color = TvEmerald,
            )
            Text(
              text = stringResource(id = R.string.tv_connected_device, phoneName),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
              onClick = { refreshTrigger += 1 },
              colors = ButtonDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onBackground,
                focusedContainerColor = MaterialTheme.colorScheme.primary,
                focusedContentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier.testTag("tv_refresh_button"),
            ) {
              Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(id = R.string.tv_action_refresh), style = MaterialTheme.typography.labelLarge)
            }
            Button(
              onClick = { showMetrics = !showMetrics },
              colors = ButtonDefaults.colors(
                containerColor = if (showMetrics) {
                  MaterialTheme.colorScheme.secondary
                } else {
                  MaterialTheme.colorScheme.surfaceVariant
                },
                contentColor = if (showMetrics) {
                  MaterialTheme.colorScheme.onSecondary
                } else {
                  MaterialTheme.colorScheme.onBackground
                },
                focusedContainerColor = MaterialTheme.colorScheme.primary,
                focusedContentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier.testTag("tv_metrics_toggle_button"),
            ) {
              Icon(imageVector = Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(id = R.string.tv_action_metrics), style = MaterialTheme.typography.labelLarge)
            }
            Button(
              onClick = onOpenJournal,
              colors = ButtonDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onBackground,
                focusedContainerColor = MaterialTheme.colorScheme.primary,
                focusedContentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier.testTag("tv_journal_button"),
            ) {
              Icon(imageVector = Icons.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(id = R.string.tv_action_journal), style = MaterialTheme.typography.labelLarge)
            }
            Button(
              onClick = onDisconnect,
              colors = ButtonDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onBackground,
                focusedContainerColor = MaterialTheme.colorScheme.primary,
                focusedContentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier.testTag("tv_disconnect_button"),
            ) {
              Icon(imageVector = Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(id = R.string.tv_action_disconnect), style = MaterialTheme.typography.labelLarge)
            }
          }
        }

        val currentError = listError
        when {
          isLoadingList && items.isEmpty() -> {
            Box(
              modifier = Modifier.fillMaxSize(),
              contentAlignment = Alignment.Center,
            ) {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.secondary,
                  modifier = Modifier.size(40.dp),
                )
                Text(
                  text = stringResource(id = R.string.tv_loading_media),
                  style = MaterialTheme.typography.headlineSmall,
                  color = MaterialTheme.colorScheme.onBackground,
                )
              }
            }
          }
          currentError != null -> {
            Box(
              modifier = Modifier.fillMaxSize(),
              contentAlignment = Alignment.Center,
            ) {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(horizontal = 36.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.ErrorOutline,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.tertiary,
                  modifier = Modifier.size(48.dp),
                )
                Text(
                  text = stringResource(id = R.string.tv_error_media_title),
                  style = MaterialTheme.typography.headlineSmall,
                  color = MaterialTheme.colorScheme.tertiary,
                )
                Text(
                  text = currentError,
                  style = MaterialTheme.typography.bodyLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  textAlign = TextAlign.Center,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                  Button(
                    onClick = { refreshTrigger += 1 },
                    colors = ButtonDefaults.colors(
                      containerColor = MaterialTheme.colorScheme.primary,
                      contentColor = MaterialTheme.colorScheme.onPrimary,
                      focusedContainerColor = MaterialTheme.colorScheme.secondary,
                      focusedContentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                    modifier = Modifier.testTag("tv_retry_button"),
                  ) {
                    Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(id = R.string.tv_action_retry), style = MaterialTheme.typography.labelLarge)
                  }
                  Button(
                    onClick = onOpenJournal,
                    colors = ButtonDefaults.colors(
                      containerColor = MaterialTheme.colorScheme.surfaceVariant,
                      contentColor = MaterialTheme.colorScheme.onBackground,
                      focusedContainerColor = MaterialTheme.colorScheme.primary,
                      focusedContentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                  ) {
                    Icon(imageVector = Icons.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(id = R.string.tv_action_journal), style = MaterialTheme.typography.labelLarge)
                  }
                }
              }
            }
          }
          items.isEmpty() -> {
            Box(
              modifier = Modifier.fillMaxSize(),
              contentAlignment = Alignment.Center,
            ) {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(horizontal = 48.dp),
              ) {
                Text(
                  text = stringResource(id = R.string.tv_empty_media),
                  style = MaterialTheme.typography.bodyLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  textAlign = TextAlign.Center,
                )
                Button(
                  onClick = { refreshTrigger += 1 },
                  colors = ButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    focusedContainerColor = MaterialTheme.colorScheme.primary,
                    focusedContentColor = MaterialTheme.colorScheme.onPrimary,
                  ),
                  modifier = Modifier.testTag("tv_empty_retry_button"),
                ) {
                  Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(text = stringResource(id = R.string.tv_action_retry), style = MaterialTheme.typography.labelLarge)
                }
              }
            }
          }
          else -> {
            LazyVerticalGrid(
              columns = GridCells.Fixed(4),
              contentPadding = PaddingValues(bottom = 24.dp),
              horizontalArrangement = Arrangement.spacedBy(16.dp),
              verticalArrangement = Arrangement.spacedBy(16.dp),
              modifier = Modifier.fillMaxSize(),
            ) {
              itemsIndexed(
                items = items,
                key = { _, item -> item.id },
              ) { index, item ->
                TvMediaGridTile(
                  item = item,
                  mediaClient = mediaClient,
                  onClick = { selectedIndex = index },
                )
              }
            }
          }
        }
      }
    }

    if (showMetrics && !isFullscreen) {
      MetricsHudOverlay(
        metrics = latestMetrics,
        cacheUsedBytes = mediaClient.thumbCache.sizeBytes() + mediaClient.photoCache.sizeBytes(),
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .padding(24.dp),
      )
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMediaGridTile(
  item: MediaItem,
  mediaClient: TvMediaClient,
  onClick: () -> Unit,
) {
  var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
  var hasError by remember(item.id) { mutableStateOf(false) }
  val scope = rememberCoroutineScope()

  // Charge la miniature à l'affichage et ANNULE immédiatement si la tuile sort de l'écran.
  DisposableEffect(item.id, mediaClient) {
    val job: Job = scope.launch {
      hasError = false
      runCatching {
        mediaClient.fetchThumbnail(item, targetWidth = 360, targetHeight = 240).bytes
      }.onSuccess { bytes ->
        val decoded = withContext(Dispatchers.Default) {
          BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        if (decoded != null) {
          bitmap = decoded
        } else {
          hasError = true
        }
      }.onFailure {
        hasError = true
      }
    }
    onDispose {
      job.cancel()
      mediaClient.cancelByTagPrefix("thumb_${item.id}")
    }
  }

  Card(
    onClick = onClick,
    colors = CardDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    border = CardDefaults.border(
      focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary)),
    ),
    modifier = Modifier
      .aspectRatio(4f / 3f)
      .fillMaxWidth()
      .testTag("tv_tile_${item.id}"),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      val bmp = bitmap
      if (bmp != null) {
        Image(
          bitmap = bmp.asImageBitmap(),
          contentDescription = item.displayName,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
      } else if (hasError) {
        Column(
          modifier = Modifier.align(Alignment.Center),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.BrokenImage,
            contentDescription = stringResource(id = R.string.tv_tile_error),
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(28.dp),
          )
          Text(
            text = stringResource(id = R.string.tv_tile_error),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.tertiary,
          )
        }
      }
      if (item.type == MediaType.VIDEO) {
        Icon(
          imageVector = Icons.Rounded.PlayCircleOutline,
          contentDescription = stringResource(id = R.string.tv_badge_video),
          tint = Color.White,
          modifier = Modifier
            .align(Alignment.Center)
            .size(38.dp),
        )
      }
      Box(
        modifier = Modifier
          .align(Alignment.BottomStart)
          .fillMaxWidth()
          .background(Color.Black.copy(alpha = 0.55f))
          .padding(horizontal = 8.dp, vertical = 4.dp),
      ) {
        Text(
          text = item.displayName,
          style = MaterialTheme.typography.bodyMedium,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvFullscreenPhotoViewer(
  items: List<MediaItem>,
  currentIndex: Int,
  mediaClient: TvMediaClient,
  prefetcher: PhotoPrefetcher,
  tvWidth: Int,
  tvHeight: Int,
  onChangeIndex: (Int) -> Unit,
  onClose: () -> Unit,
) {
  val item = items[currentIndex]
  val viewerFocus = remember { FocusRequester() }

  var displayedBitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
  var viewerError by remember(item.id) { mutableStateOf<String?>(null) }

  // Mode immersif strict : aucune info à l'écran par défaut.
  // N'apparaît que sur appui OK, puis disparaît automatiquement après 3 s.
  var showInfoOverlay by remember { mutableStateOf(false) }
  var overlayTrigger by remember { mutableIntStateOf(0) }
  var currentClockText by remember { mutableStateOf("") }

  LaunchedEffect(Unit) {
    viewerFocus.requestFocus()
  }

  LaunchedEffect(showInfoOverlay, overlayTrigger) {
    if (showInfoOverlay) {
      currentClockText = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date())
      delay(3_000L)
      showInfoOverlay = false
    }
  }

  // 1) Affiche la miniature immédiatement, 2) charge l'image à la résolution réelle de la TV,
  // 3) précharge les 3 suivantes et la précédente.
  LaunchedEffect(item.id, tvWidth, tvHeight) {
    viewerError = null

    val thumbBytes = runCatching {
      mediaClient.fetchThumbnail(item, 360, 240).bytes
    }.getOrNull()
    if (thumbBytes != null && displayedBitmap == null) {
      displayedBitmap = withContext(Dispatchers.Default) {
        BitmapFactory.decodeByteArray(thumbBytes, 0, thumbBytes.size)
      }
    }

    if (item.type == MediaType.PHOTO) {
      runCatching {
        mediaClient.fetchPhoto(item, maxWidth = tvWidth, maxHeight = tvHeight).bytes
      }.onSuccess { fullBytes ->
        val decoded = withContext(Dispatchers.Default) {
          BitmapFactory.decodeByteArray(fullBytes, 0, fullBytes.size)
        }
        if (decoded != null) {
          displayedBitmap = decoded
        } else {
          viewerError = "Format d’image illisible."
        }
      }.onFailure { err ->
        viewerError = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
      }
    }

    prefetcher.prefetchAround(items, currentIndex, tvWidth, tvHeight)
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black)
      .focusRequester(viewerFocus)
      .focusable()
      .onKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) {
          when (event.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
              if (showInfoOverlay) {
                showInfoOverlay = false
              } else {
                showInfoOverlay = true
                overlayTrigger += 1
              }
              true
            }
            Key.DirectionRight -> {
              if (currentIndex < items.lastIndex) {
                onChangeIndex(currentIndex + 1)
                if (showInfoOverlay) overlayTrigger += 1
              }
              true
            }
            Key.DirectionLeft -> {
              if (currentIndex > 0) {
                onChangeIndex(currentIndex - 1)
                if (showInfoOverlay) overlayTrigger += 1
              }
              true
            }
            Key.Back, Key.Escape -> {
              onClose()
              true
            }
            else -> false
          }
        } else {
          false
        }
      }
      .testTag("tv_fullscreen_viewer"),
    contentAlignment = Alignment.Center,
  ) {
    val bmp = displayedBitmap
    if (bmp != null) {
      Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = item.displayName,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
      )
    } else if (viewerError != null) {
      Text(
        text = stringResource(id = R.string.tv_viewer_error, viewerError!!),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.tertiary,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 48.dp),
      )
    }

    // Informations affichées uniquement après appui sur OK, masquées automatiquement après 3 s.
    AnimatedVisibility(
      visible = showInfoOverlay,
      enter = fadeIn(animationSpec = tween(durationMillis = 180)),
      exit = fadeOut(animationSpec = tween(durationMillis = 350)),
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .testTag("tv_viewer_info_overlay"),
    ) {
      val dateLabel = remember(item.dateTakenMillis) {
        if (item.dateTakenMillis > 0L) {
          SimpleDateFormat("d MMM yyyy", Locale.FRANCE).format(Date(item.dateTakenMillis))
        } else {
          ""
        }
      }
      val metaParts = buildList {
        add(stringResource(id = R.string.tv_viewer_counter, currentIndex + 1, items.size))
        if (item.albumName.isNotBlank()) add(item.albumName)
        if (dateLabel.isNotBlank()) add(dateLabel)
        if (currentClockText.isNotBlank()) add(currentClockText)
      }

      Box(
        modifier = Modifier
          .fillMaxWidth()
          .background(
            Brush.verticalGradient(
              colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)),
            )
          )
          .padding(horizontal = 40.dp, vertical = 28.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = item.displayName,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = metaParts.joinToString("  •  "),
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.88f),
          )
          Text(
            text = stringResource(id = R.string.tv_viewer_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.65f),
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun MetricsHudOverlay(
  metrics: LoadMetrics?,
  cacheUsedBytes: Long,
  modifier: Modifier = Modifier,
) {
  val cacheMb = cacheUsedBytes / (1024.0 * 1024.0)
  Surface(
    colors = SurfaceDefaults.colors(containerColor = Color(0xCC0F141E)),
    shape = RoundedCornerShape(14.dp),
    border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f))),
    modifier = modifier.testTag("tv_metrics_hud"),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Text(
        text = stringResource(id = R.string.tv_metrics_title),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
      )
      if (metrics != null) {
        Text(
          text = stringResource(id = R.string.tv_metrics_time, metrics.elapsedMs),
          style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
          color = Color.White,
        )
        Text(
          text = stringResource(id = R.string.tv_metrics_speed, metrics.throughputMbpsOrKbps),
          style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
          color = TvEmerald,
        )
        Text(
          text = stringResource(id = R.string.tv_metrics_size, metrics.bytes / 1024L),
          style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
          color = Color.White.copy(alpha = 0.9f),
        )
        if (metrics.resolutionLabel.isNotBlank()) {
          Text(
            text = stringResource(id = R.string.tv_metrics_res, metrics.resolutionLabel),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            color = Color.White.copy(alpha = 0.85f),
          )
        }
      }
      Text(
        text = stringResource(id = R.string.tv_metrics_cache, String.format(Locale.FRANCE, "%.1f", cacheMb).replace(',', '.').toDoubleOrNull() ?: cacheMb),
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.secondary,
      )
      Text(
        text = stringResource(id = R.string.tv_metrics_prefetch),
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White.copy(alpha = 0.72f),
      )
    }
  }
}
