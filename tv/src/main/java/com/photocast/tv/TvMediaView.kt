package com.photocast.tv

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.photocast.shared.PhotoCastConstants
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.media.ImageSamplingMath
import com.photocast.shared.media.LoadMetrics
import com.photocast.shared.media.MediaItem
import com.photocast.shared.media.MediaType
import com.photocast.shared.media.MusicTrackInfo
import com.photocast.shared.media.PhotoPrefetcher
import com.photocast.shared.media.PlaybackStatusReport
import com.photocast.shared.media.RemoteCommand
import com.photocast.shared.media.SlideshowTransition
import com.photocast.shared.media.TvMediaClient
import com.photocast.tv.ui.theme.TvEmerald
import com.photocast.tv.ui.theme.TvFavoriteRose
import com.photocast.tv.ui.theme.TvGlassSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MEDIA_PAGE_SIZE = 160

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvConnectedMediaScreen(
  phoneName: String,
  mediaClient: TvMediaClient,
  onOpenJournal: () -> Unit,
  onOpenUpdates: () -> Unit,
  onFullscreenChanged: (Boolean) -> Unit,
  onDisconnect: () -> Unit,
) {
  val context = LocalContext.current
  val displayMetrics = context.resources.displayMetrics
  val targetDisplay = remember(displayMetrics.widthPixels, displayMetrics.heightPixels) {
    ImageSamplingMath.resolveTargetDisplaySize(displayMetrics.widthPixels, displayMetrics.heightPixels)
  }
  val tvWidth = targetDisplay.width
  val tvHeight = targetDisplay.height

  val positionStore = remember(context) { TvPlaybackPositionStore(context) }
  var hasRestoredPosition by remember(mediaClient) { mutableStateOf(false) }

  val scope = rememberCoroutineScope()
  val prefetcher = remember(mediaClient) { PhotoPrefetcher(mediaClient, scope) }

  var items by remember(mediaClient) { mutableStateOf<List<MediaItem>>(emptyList()) }
  var totalMediaCount by remember(mediaClient) { mutableIntStateOf(0) }
  var nextPageOffset by remember(mediaClient) { mutableIntStateOf(0) }
  var isLoadingList by remember(mediaClient) { mutableStateOf(true) }
  var isLoadingMore by remember(mediaClient) { mutableStateOf(false) }
  var listError by remember(mediaClient) { mutableStateOf<String?>(null) }
  var refreshTrigger by remember(mediaClient) { mutableIntStateOf(0) }
  var musicRefreshTrigger by remember(mediaClient) { mutableIntStateOf(0) }
  var musicInfo by remember(mediaClient) { mutableStateOf(MusicTrackInfo()) }
  var viewerPlaylistFilter by remember(mediaClient) { mutableStateOf<String?>(null) }

  // Navigation latérale & filtres actifs
  var activeSection by remember(mediaClient) { mutableStateOf(TvNavSection.HOME) }
  var activeGroup by remember(mediaClient) { mutableStateOf<MediaGroup?>(null) }
  var focusedHeroItem by remember(mediaClient) { mutableStateOf<MediaItem?>(null) }

  // Configuration du diaporama (PARTIE 3 & 4)
  var slideshowConfig by remember(mediaClient) { mutableStateOf(TvSlideshowConfig()) }
  var musicVolume by remember(mediaClient) { mutableFloatStateOf(0.8f) }

  // Favoris en mémoire pour la session (effacés automatiquement à la déconnexion)
  var sessionFavoriteIds by remember(mediaClient) { mutableStateOf<Set<Long>>(emptySet()) }
  var lastViewedItemId by remember(mediaClient) { mutableStateOf<Long?>(null) }

  // État plein écran (visionneuse photo, diaporama ou lecteur vidéo)
  var viewerItems by remember(mediaClient) { mutableStateOf<List<MediaItem>>(emptyList()) }
  var viewerIndex by remember(mediaClient) { mutableIntStateOf(-1) }
  var isSlideshowActive by remember(mediaClient) { mutableStateOf(false) }
  var slideshowPlaying by remember(mediaClient) { mutableStateOf(false) }

  var showMetrics by remember { mutableStateOf(false) }
  var remotePlaybackSignal by remember { mutableStateOf<Pair<Int, RemotePlaybackAction>?>(null) }
  var remoteSignalCounter by remember { mutableIntStateOf(0) }

  val photosGridState = rememberLazyGridState()
  val videosGridState = rememberLazyGridState()
  val favoritesGridState = rememberLazyGridState()
  val groupGridState = rememberLazyGridState()

  val isFullscreen = viewerIndex in viewerItems.indices
  val activeFullscreenItem = if (isFullscreen) viewerItems[viewerIndex] else null
  val isVideoPlayingNow = activeFullscreenItem?.type == MediaType.VIDEO

  DisposableEffect(isFullscreen) {
    onFullscreenChanged(isFullscreen)
    onDispose {
      if (isFullscreen) onFullscreenChanged(false)
    }
  }

  // Musique de fond : active uniquement pendant le diaporama photo, coupée automatiquement pendant les vidéos !
  val shouldPlaySlideshowMusic = isSlideshowActive &&
    isFullscreen &&
    !isVideoPlayingNow &&
    slideshowPlaying &&
    slideshowConfig.musicEnabled &&
    musicInfo.available

  if (isSlideshowActive && isFullscreen) {
    SlideshowMusicEffect(
      mediaClient = mediaClient,
      musicInfo = musicInfo,
      shouldPlay = shouldPlaySlideshowMusic,
      volume = musicVolume,
    )
  }

  val latestMetrics by mediaClient.latestMetrics.collectAsStateWithLifecycle()

  fun toggleFavorite(itemId: Long) {
    val item = items.firstOrNull { it.id == itemId }
    val currentlyFav = (item?.isFavorite == true) || sessionFavoriteIds.contains(itemId)
    sessionFavoriteIds = if (currentlyFav) {
      sessionFavoriteIds - itemId
    } else {
      sessionFavoriteIds + itemId
    }
  }

  fun isItemFavorite(item: MediaItem): Boolean =
    item.isFavorite || sessionFavoriteIds.contains(item.id)

  fun openMedia(
    item: MediaItem,
    playlist: List<MediaItem>,
    slideshow: Boolean = false,
    playlistFilter: String? = null,
  ) {
    val safeList = if (playlist.isEmpty()) items else playlist
    val idx = safeList.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
    lastViewedItemId = item.id
    viewerItems = safeList
    viewerIndex = idx
    viewerPlaylistFilter = playlistFilter
    isSlideshowActive = slideshow
    slideshowPlaying = slideshow
  }

  fun launchConfiguredSlideshow() {
    val playlist = buildSlideshowPlaylist(
      items = items,
      config = slideshowConfig,
      todayLabel = context.getString(R.string.tv_group_today),
      thisWeekLabel = context.getString(R.string.tv_group_this_week),
      unknownDateLabel = context.getString(R.string.tv_group_unknown_date),
    )
    if (playlist.isEmpty()) {
      activeSection = TvNavSection.SLIDESHOW
      return
    }
    openMedia(playlist.first(), playlist, slideshow = true)
  }

  fun closeViewer() {
    if (viewerIndex in viewerItems.indices) {
      lastViewedItemId = viewerItems[viewerIndex].id
    }
    prefetcher.cancelAll()
    viewerIndex = -1
    viewerPlaylistFilter = null
    isSlideshowActive = false
    slideshowPlaying = false
  }

  fun loadNextPage() {
    if (isLoadingList || isLoadingMore) return
    val currentOffset = nextPageOffset
    if (currentOffset <= 0 || currentOffset >= totalMediaCount) return
    isLoadingMore = true
    scope.launch {
      try {
        val page = withContext(Dispatchers.IO) {
          mediaClient.fetchMediaPage(offset = currentOffset, limit = MEDIA_PAGE_SIZE)
        }
        totalMediaCount = page.totalCount
        if (page.items.isEmpty()) {
          nextPageOffset = totalMediaCount
        } else {
          val existingIds = items.asSequence().map { it.id }.toHashSet()
          val appended = page.items.filter { existingIds.add(it.id) }
          if (appended.isNotEmpty()) {
            items = items + appended
            when (viewerPlaylistFilter) {
              "ALL" -> viewerItems = viewerItems + appended
              "PHOTOS" -> {
                val newPhotos = appended.filter { it.type == MediaType.PHOTO }
                if (newPhotos.isNotEmpty()) viewerItems = viewerItems + newPhotos
              }
              "VIDEOS" -> {
                val newVideos = appended.filter { it.type == MediaType.VIDEO }
                if (newVideos.isNotEmpty()) viewerItems = viewerItems + newVideos
              }
            }
          }
          nextPageOffset = currentOffset + MEDIA_PAGE_SIZE
          if (nextPageOffset > totalMediaCount) nextPageOffset = totalMediaCount
          PhotoCastLog.info(
            "Médias TV",
            "Page suivante chargée : ${items.size} / $totalMediaCount média(s).",
          )
        }
      } catch (cancel: CancellationException) {
        throw cancel
      } catch (err: Throwable) {
        PhotoCastLog.warn(
          "Médias TV",
          "Échec chargement page suivante (offset=$currentOffset) : ${err.message ?: err.javaClass.simpleName}",
        )
      } finally {
        isLoadingMore = false
      }
    }
  }

  // Commandes temps réel via WebSocket TLS (télécommande complète PARTIE 4)
  DisposableEffect(mediaClient) {
    mediaClient.connectCommandsWebSocketMessages { msg ->
      scope.launch(Dispatchers.Main) {
        when (msg.command) {
          RemoteCommand.NEXT -> {
            if (isFullscreen && viewerItems.isNotEmpty()) {
              viewerIndex = (viewerIndex + 1) % viewerItems.size
              lastViewedItemId = viewerItems[viewerIndex].id
            } else if (items.isNotEmpty()) {
              openMedia(items.first(), items)
            }
          }
          RemoteCommand.PREV -> {
            if (isFullscreen && viewerItems.isNotEmpty()) {
              viewerIndex = (viewerIndex - 1 + viewerItems.size) % viewerItems.size
              lastViewedItemId = viewerItems[viewerIndex].id
            } else if (items.isNotEmpty()) {
              openMedia(items.first(), items)
            }
          }
          RemoteCommand.MEDIA_UPDATED -> refreshTrigger += 1
          RemoteCommand.MUSIC_UPDATED -> musicRefreshTrigger += 1
          RemoteCommand.TOGGLE_METRICS -> showMetrics = !showMetrics
          RemoteCommand.DISCONNECT -> onDisconnect()
          RemoteCommand.PLAY -> {
            if (!isFullscreen && items.isNotEmpty()) {
              launchConfiguredSlideshow()
            } else {
              if (isSlideshowActive) slideshowPlaying = true
              remoteSignalCounter += 1
              remotePlaybackSignal = remoteSignalCounter to RemotePlaybackAction.PLAY
            }
          }
          RemoteCommand.PAUSE -> {
            if (isSlideshowActive) slideshowPlaying = false
            remoteSignalCounter += 1
            remotePlaybackSignal = remoteSignalCounter to RemotePlaybackAction.PAUSE
          }
          RemoteCommand.SET_SPEED -> {
            val sec = msg.intervalSeconds?.coerceIn(3, 30)
            if (sec != null) {
              slideshowConfig = slideshowConfig.copy(intervalSeconds = sec)
            }
          }
          RemoteCommand.SET_TRANSITION -> {
            val name = msg.transitionName
            val parsed = SlideshowTransition.entries.firstOrNull { it.name == name }
            if (parsed != null) {
              slideshowConfig = slideshowConfig.copy(transition = parsed)
            }
          }
          RemoteCommand.SET_MUSIC_VOLUME -> {
            val vol = msg.musicVolume
            if (vol != null) {
              musicVolume = vol.coerceIn(0f, 1f)
            }
          }
          RemoteCommand.SET_MUSIC_ENABLED -> {
            val enabled = msg.musicEnabled
            if (enabled != null) {
              slideshowConfig = slideshowConfig.copy(musicEnabled = enabled)
            }
          }
        }
      }
    }
    onDispose {
      prefetcher.cancelAll()
    }
  }

  // Remontée d'état en direct vers la télécommande téléphone
  LaunchedEffect(
    mediaClient,
    activeFullscreenItem?.id,
    viewerIndex,
    viewerItems.size,
    isSlideshowActive,
    slideshowPlaying,
    slideshowConfig.intervalSeconds,
    slideshowConfig.transition,
    slideshowConfig.musicEnabled,
    musicVolume,
  ) {
    val active = activeFullscreenItem
    val report = if (active != null) {
      PlaybackStatusReport(
        mediaId = active.id,
        displayName = active.displayName,
        albumName = active.albumName,
        isVideo = active.type == MediaType.VIDEO,
        isPlaying = if (isSlideshowActive) slideshowPlaying else active.type == MediaType.VIDEO,
        isSlideshow = isSlideshowActive,
        index = viewerIndex.coerceAtLeast(0),
        totalCount = viewerItems.size,
        intervalSeconds = slideshowConfig.intervalSeconds,
        transitionName = slideshowConfig.transition.name,
        musicVolume = musicVolume,
        musicEnabled = slideshowConfig.musicEnabled,
      )
    } else {
      PlaybackStatusReport(
        mediaId = 0L,
        isPlaying = false,
        isSlideshow = false,
        intervalSeconds = slideshowConfig.intervalSeconds,
        transitionName = slideshowConfig.transition.name,
        musicVolume = musicVolume,
        musicEnabled = slideshowConfig.musicEnabled,
      )
    }
    withContext(Dispatchers.IO) {
      mediaClient.reportPlaybackStatus(report)
    }
  }

  LaunchedEffect(mediaClient, musicRefreshTrigger) {
    runCatching { mediaClient.fetchMusicInfo() }
      .onSuccess { info -> musicInfo = info }
  }

  LaunchedEffect(activeSection, activeGroup?.key, lastViewedItemId, hasRestoredPosition) {
    if (hasRestoredPosition) {
      positionStore.save(
        section = activeSection,
        albumKey = if (activeGroup?.kind == GroupFilterKind.ALBUM) activeGroup?.key else null,
        lastMediaId = lastViewedItemId,
      )
    }
  }

  LaunchedEffect(mediaClient, refreshTrigger) {
    if (refreshTrigger > 0) {
      // Regroupe les notifications MEDIA_UPDATED rapprochées pour éviter toute rafale /api/media
      delay(300L)
    }
    isLoadingList = true
    listError = null
    try {
      val page = withContext(Dispatchers.IO) {
        mediaClient.fetchMediaPage(offset = 0, limit = MEDIA_PAGE_SIZE)
      }
      items = page.items
      totalMediaCount = page.totalCount
      nextPageOffset = page.items.size.coerceAtMost(page.totalCount)

      if (!hasRestoredPosition && page.items.isNotEmpty()) {
        hasRestoredPosition = true
        val saved = positionStore.load()
        val restoredSection = TvNavSection.entries.firstOrNull { it.name == saved.sectionName } ?: TvNavSection.HOME
        activeSection = restoredSection
        if (!saved.albumKey.isNullOrBlank()) {
          activeGroup = groupMediaByAlbum(page.items).firstOrNull { it.key == saved.albumKey }
        }
        val restoredItem = if (saved.lastMediaId > 0L) {
          page.items.firstOrNull { it.id == saved.lastMediaId }
        } else {
          null
        }
        if (restoredItem != null) {
          lastViewedItemId = restoredItem.id
          focusedHeroItem = restoredItem
        } else if (focusedHeroItem == null || page.items.none { it.id == focusedHeroItem?.id }) {
          focusedHeroItem = page.items.firstOrNull { it.type == MediaType.PHOTO } ?: page.items.firstOrNull()
        }
      } else {
        if (focusedHeroItem == null || page.items.none { it.id == focusedHeroItem?.id }) {
          focusedHeroItem = page.items.firstOrNull { it.type == MediaType.PHOTO } ?: page.items.firstOrNull()
        }
        if (activeGroup != null) {
          val current = activeGroup!!
          activeGroup = when (current.kind) {
            GroupFilterKind.ALBUM -> groupMediaByAlbum(page.items).firstOrNull { it.key == current.key }
            GroupFilterKind.DATE -> groupMediaByDate(
              page.items,
              todayLabel = context.getString(R.string.tv_group_today),
              thisWeekLabel = context.getString(R.string.tv_group_this_week),
              unknownDateLabel = context.getString(R.string.tv_group_unknown_date),
            ).firstOrNull { it.key == current.key }
            GroupFilterKind.LOCATION -> groupMediaByLocation(page.items).firstOrNull { it.key == current.key }
          }
        }
      }
      if (viewerIndex !in viewerItems.indices) {
        viewerIndex = -1
        isSlideshowActive = false
        slideshowPlaying = false
      }
    } catch (cancel: CancellationException) {
      throw cancel
    } catch (err: Throwable) {
      listError = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
      PhotoCastLog.error("Médias TV", "Échec chargement liste", err)
    }
    isLoadingList = false
  }

  val photoItems = remember(items) { items.filter { it.type == MediaType.PHOTO } }
  val videoItems = remember(items) { items.filter { it.type == MediaType.VIDEO } }
  val favoriteItems = remember(items, sessionFavoriteIds) {
    items.filter { it.isFavorite || sessionFavoriteIds.contains(it.id) }
  }
  val albumGroups = remember(items) { groupMediaByAlbum(items) }

  // Préchargement paginé dans la visionneuse dès qu'on approche de la fin des éléments chargés
  LaunchedEffect(isFullscreen, viewerIndex, viewerItems.size, nextPageOffset, totalMediaCount) {
    if (isFullscreen && nextPageOffset < totalMediaCount && viewerIndex >= (viewerItems.lastIndex - 10).coerceAtLeast(0)) {
      loadNextPage()
    }
  }

  Box(modifier = Modifier.fillMaxSize()) {
    if (isFullscreen && activeFullscreenItem != null) {
      BackHandler { closeViewer() }
      if (activeFullscreenItem.type == MediaType.VIDEO) {
        TvFullscreenVideoPlayer(
          item = activeFullscreenItem,
          currentIndex = viewerIndex,
          totalCount = viewerItems.size,
          mediaClient = mediaClient,
          remotePlaybackSignal = remotePlaybackSignal,
          autoAdvanceOnEnd = isSlideshowActive && slideshowPlaying && viewerItems.size > 1,
          isSlideshow = isSlideshowActive,
          onToggleSlideshowPlaying = { playing ->
            if (isSlideshowActive) slideshowPlaying = playing
          },
          onVideoEnded = {
            if (viewerIndex < viewerItems.lastIndex) {
              viewerIndex += 1
              lastViewedItemId = viewerItems[viewerIndex].id
            } else if (slideshowConfig.loop && viewerItems.size > 1) {
              viewerIndex = 0
              lastViewedItemId = viewerItems[viewerIndex].id
            } else {
              slideshowPlaying = false
            }
          },
          onPreviousItem = {
            if (viewerIndex > 0) {
              viewerIndex -= 1
              lastViewedItemId = viewerItems[viewerIndex].id
            } else if (isSlideshowActive && slideshowConfig.loop && viewerItems.size > 1) {
              viewerIndex = viewerItems.lastIndex
              lastViewedItemId = viewerItems[viewerIndex].id
            }
          },
          onNextItem = {
            if (viewerIndex < viewerItems.lastIndex) {
              viewerIndex += 1
              lastViewedItemId = viewerItems[viewerIndex].id
            } else if (isSlideshowActive && slideshowConfig.loop && viewerItems.size > 1) {
              viewerIndex = 0
              lastViewedItemId = viewerItems[viewerIndex].id
            }
          },
          onClose = ::closeViewer,
        )
      } else {
        TvFullscreenPhotoViewer(
          items = viewerItems,
          currentIndex = viewerIndex,
          isSlideshow = isSlideshowActive,
          slideshowPlaying = slideshowPlaying,
          slideshowConfig = slideshowConfig,
          musicInfo = musicInfo,
          isFavorite = isItemFavorite(activeFullscreenItem),
          mediaClient = mediaClient,
          prefetcher = prefetcher,
          tvWidth = tvWidth,
          tvHeight = tvHeight,
          onSetSlideshowPlaying = { slideshowPlaying = it },
          onToggleFavorite = { toggleFavorite(activeFullscreenItem.id) },
          onChangeIndex = { next ->
            viewerIndex = next
            lastViewedItemId = viewerItems[next].id
          },
          onClose = ::closeViewer,
        )
      }
    } else {
      // Fond plein écran dynamique avec la vignette focalisée
      TvHeroBackdrop(
        item = focusedHeroItem ?: items.firstOrNull(),
        mediaClient = mediaClient,
      )

      if (activeGroup != null) {
        BackHandler { activeGroup = null }
      } else if (activeSection != TvNavSection.HOME) {
        BackHandler { activeSection = TvNavSection.HOME }
      }

      Row(modifier = Modifier.fillMaxSize()) {
        TvSideNavigationRail(
          activeSection = activeSection,
          onSelectSection = { section ->
            activeGroup = null
            activeSection = section
          },
        )

        Box(
          modifier = Modifier
            .weight(1f)
            .fillMaxSize()
            .padding(start = 18.dp),
        ) {
          val currentError = listError
          when {
            isLoadingList && items.isEmpty() -> {
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                  )
                  Text(
                    text = stringResource(id = R.string.tv_loading_media),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                  )
                }
              }
            }
            currentError != null && items.isEmpty() -> {
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(14.dp),
                  modifier = Modifier.padding(horizontal = 40.dp),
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
                        containerColor = TvGlassSurface,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                        focusedContainerColor = MaterialTheme.colorScheme.primary,
                        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
                      ),
                    ) {
                      Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                      )
                      Spacer(modifier = Modifier.width(6.dp))
                      Text(text = stringResource(id = R.string.tv_action_journal), style = MaterialTheme.typography.labelLarge)
                    }
                  }
                }
              }
            }
            items.isEmpty() && activeSection != TvNavSection.SETTINGS -> {
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                TvEmptyStateCard(
                  message = stringResource(id = R.string.tv_empty_media),
                  icon = Icons.Rounded.PhotoLibrary,
                  actionLabel = stringResource(id = R.string.tv_action_retry),
                  onAction = { refreshTrigger += 1 },
                  actionTestTag = "tv_empty_retry_button",
                )
              }
            }
            activeGroup != null -> {
              val group = activeGroup!!
              Column(
                modifier = Modifier.fillMaxSize().padding(top = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                  Button(
                    onClick = { activeGroup = null },
                    colors = ButtonDefaults.colors(
                      containerColor = TvGlassSurface,
                      contentColor = MaterialTheme.colorScheme.onBackground,
                      focusedContainerColor = MaterialTheme.colorScheme.primary,
                      focusedContentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.testTag("tv_group_back_button"),
                  ) {
                    Icon(
                      imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(id = R.string.tv_action_back), style = MaterialTheme.typography.labelLarge)
                  }
                  Column {
                    Text(
                      text = group.title,
                      style = MaterialTheme.typography.headlineSmall,
                      color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                      text = stringResource(id = R.string.tv_group_count, group.items.size),
                      style = MaterialTheme.typography.bodyMedium,
                      color = MaterialTheme.colorScheme.secondary,
                    )
                  }
                }
                TvMosaicMediaGrid(
                  items = group.items,
                  favoriteIds = sessionFavoriteIds,
                  lastViewedItemId = lastViewedItemId,
                  gridState = groupGridState,
                  mediaClient = mediaClient,
                  onOpenItem = { item -> openMedia(item, group.items) },
                  onFocusItem = { focusedHeroItem = it },
                  onLoadMore = ::loadNextPage,
                )
              }
            }
            else -> {
              AnimatedContent(
                targetState = activeSection,
                transitionSpec = {
                  fadeIn(tween(220)) togetherWith fadeOut(tween(150))
                },
                label = "tv_section_transition",
                modifier = Modifier.fillMaxSize(),
              ) { section ->
                when (section) {
                  TvNavSection.HOME -> TvHomeShowcase(
                    phoneName = phoneName,
                    items = items,
                    favoriteIds = sessionFavoriteIds,
                    heroItem = focusedHeroItem,
                    lastViewedItemId = lastViewedItemId,
                    mediaClient = mediaClient,
                    onFocusItem = { focusedHeroItem = it },
                    onOpenItem = { item, list ->
                      openMedia(item, list, playlistFilter = if (list === items) "ALL" else null)
                    },
                    onOpenGroup = { activeGroup = it },
                    onToggleFavorite = ::toggleFavorite,
                    onStartSlideshow = ::launchConfiguredSlideshow,
                  )

                  TvNavSection.PHOTOS -> SectionScaffold(
                    title = stringResource(id = R.string.tv_nav_photos),
                    subtitle = stringResource(id = R.string.tv_section_photos_subtitle, photoItems.size),
                  ) {
                    if (photoItems.isEmpty()) {
                      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        TvEmptyStateCard(
                          message = stringResource(id = R.string.tv_empty_photos),
                          icon = Icons.Rounded.PhotoLibrary,
                        )
                      }
                    } else {
                      TvMosaicMediaGrid(
                        items = photoItems,
                        favoriteIds = sessionFavoriteIds,
                        lastViewedItemId = lastViewedItemId,
                        gridState = photosGridState,
                        mediaClient = mediaClient,
                        onOpenItem = { item -> openMedia(item, photoItems, playlistFilter = "PHOTOS") },
                        onFocusItem = { focusedHeroItem = it },
                        onLoadMore = ::loadNextPage,
                      )
                    }
                  }

                  TvNavSection.VIDEOS -> SectionScaffold(
                    title = stringResource(id = R.string.tv_nav_videos),
                    subtitle = stringResource(id = R.string.tv_section_videos_subtitle, videoItems.size),
                    action = if (videoItems.size > 1) {
                      {
                        Button(
                          onClick = { openMedia(videoItems.first(), videoItems, slideshow = true) },
                          colors = ButtonDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            focusedContainerColor = MaterialTheme.colorScheme.onBackground,
                            focusedContentColor = MaterialTheme.colorScheme.background,
                          ),
                          modifier = Modifier.testTag("tv_play_videos_slideshow_button"),
                        ) {
                          Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                          )
                          Spacer(modifier = Modifier.width(8.dp))
                          Text(
                            text = stringResource(id = R.string.tv_action_play_videos_slideshow),
                            style = MaterialTheme.typography.labelLarge,
                          )
                        }
                      }
                    } else {
                      null
                    },
                  ) {
                    if (videoItems.isEmpty()) {
                      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        TvEmptyStateCard(
                          message = stringResource(id = R.string.tv_empty_videos),
                          icon = Icons.Rounded.VideoLibrary,
                        )
                      }
                    } else {
                      TvMosaicMediaGrid(
                        items = videoItems,
                        favoriteIds = sessionFavoriteIds,
                        lastViewedItemId = lastViewedItemId,
                        gridState = videosGridState,
                        mediaClient = mediaClient,
                        onOpenItem = { item -> openMedia(item, videoItems, playlistFilter = "VIDEOS") },
                        onFocusItem = { focusedHeroItem = it },
                        onLoadMore = ::loadNextPage,
                      )
                    }
                  }

                  TvNavSection.ALBUMS -> SectionScaffold(
                    title = stringResource(id = R.string.tv_nav_albums),
                    subtitle = stringResource(id = R.string.tv_section_albums_subtitle, albumGroups.size),
                  ) {
                    TvAlbumsSection(
                      groups = albumGroups,
                      mediaClient = mediaClient,
                      onOpenGroup = { activeGroup = it },
                      onFocusItem = { focusedHeroItem = it },
                    )
                  }

                  TvNavSection.FAVORITES -> SectionScaffold(
                    title = stringResource(id = R.string.tv_nav_favorites),
                    subtitle = stringResource(id = R.string.tv_section_favorites_subtitle, favoriteItems.size),
                  ) {
                    if (favoriteItems.isEmpty()) {
                      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        TvEmptyStateCard(
                          message = stringResource(id = R.string.tv_empty_favorites),
                          icon = Icons.Rounded.FavoriteBorder,
                        )
                      }
                    } else {
                      TvMosaicMediaGrid(
                        items = favoriteItems,
                        favoriteIds = sessionFavoriteIds,
                        lastViewedItemId = lastViewedItemId,
                        gridState = favoritesGridState,
                        mediaClient = mediaClient,
                        onOpenItem = { item -> openMedia(item, favoriteItems) },
                        onFocusItem = { focusedHeroItem = it },
                        onLoadMore = ::loadNextPage,
                      )
                    }
                  }

                  TvNavSection.SEARCH -> SectionScaffold(
                    title = stringResource(id = R.string.tv_nav_search),
                    subtitle = phoneName,
                  ) {
                    TvSearchSection(
                      items = items,
                      favoriteIds = sessionFavoriteIds,
                      lastViewedItemId = lastViewedItemId,
                      mediaClient = mediaClient,
                      onOpenItem = { item, list -> openMedia(item, list) },
                      onFocusItem = { focusedHeroItem = it },
                    )
                  }

                  TvNavSection.SLIDESHOW -> SectionScaffold(
                    title = stringResource(id = R.string.tv_nav_slideshow),
                    subtitle = phoneName,
                  ) {
                    TvSlideshowSettingsSection(
                      items = items,
                      config = slideshowConfig,
                      musicInfo = musicInfo,
                      onUpdateConfig = { slideshowConfig = it },
                      onStartSlideshow = ::launchConfiguredSlideshow,
                    )
                  }

                  TvNavSection.SETTINGS -> SectionScaffold(
                    title = stringResource(id = R.string.tv_settings_title),
                    subtitle = stringResource(id = R.string.tv_settings_subtitle),
                  ) {
                    TvSettingsSection(
                      phoneName = phoneName,
                      photoCount = photoItems.size,
                      videoCount = videoItems.size,
                      albumCount = albumGroups.size,
                      showMetrics = showMetrics,
                      onToggleMetrics = { showMetrics = !showMetrics },
                      onRefresh = { refreshTrigger += 1 },
                      onOpenJournal = onOpenJournal,
                      onOpenUpdates = onOpenUpdates,
                      onDisconnect = onDisconnect,
                    )
                  }
                }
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
        cacheMaxBytes = mediaClient.totalCacheBudgetBytes.toLong(),
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .padding(24.dp),
      )
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SectionScaffold(
  title: String,
  subtitle: String,
  action: (@Composable () -> Unit)? = null,
  content: @Composable () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(top = 24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(end = 36.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.displaySmall,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (action != null) {
        Spacer(modifier = Modifier.width(16.dp))
        action()
      }
    }
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      content()
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvFullscreenPhotoViewer(
  items: List<MediaItem>,
  currentIndex: Int,
  isSlideshow: Boolean,
  slideshowPlaying: Boolean,
  slideshowConfig: TvSlideshowConfig,
  musicInfo: MusicTrackInfo,
  isFavorite: Boolean,
  mediaClient: TvMediaClient,
  prefetcher: PhotoPrefetcher,
  tvWidth: Int,
  tvHeight: Int,
  onSetSlideshowPlaying: (Boolean) -> Unit,
  onToggleFavorite: () -> Unit,
  onChangeIndex: (Int) -> Unit,
  onClose: () -> Unit,
) {
  val item = items[currentIndex]
  val viewerFocus = remember { FocusRequester() }

  var displayedBitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
  var viewerError by remember(item.id) { mutableStateOf<String?>(null) }
  var consecutiveErrors by remember { mutableIntStateOf(0) }

  // Mode immersif strict (PARTIE 1) : aucune info affichée par défaut.
  var showInfoOverlay by remember { mutableStateOf(false) }
  var overlayTrigger by remember { mutableIntStateOf(0) }
  var overlayStatusToast by remember { mutableStateOf<String?>(null) }
  var currentClockText by remember { mutableStateOf("") }

  val favAddedMsg = stringResource(id = R.string.tv_favorite_added)
  val favRemovedMsg = stringResource(id = R.string.tv_favorite_removed)

  DisposableEffect(item.id) {
    onDispose {
      mediaClient.cancelByTagPrefix("photo_${item.id}")
      displayedBitmap = null
    }
  }

  LaunchedEffect(Unit) {
    viewerFocus.requestFocus()
  }

  LaunchedEffect(showInfoOverlay, overlayTrigger) {
    if (showInfoOverlay) {
      currentClockText = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date())
      delay(3_000L)
      showInfoOverlay = false
      overlayStatusToast = null
    }
  }

  // Minuterie configurable du diaporama (3 / 5 / 10 / 30 s) + respect de l'option boucle
  LaunchedEffect(
    isSlideshow,
    slideshowPlaying,
    currentIndex,
    items.size,
    slideshowConfig.intervalSeconds,
    slideshowConfig.loop,
    viewerError,
  ) {
    if (isSlideshow && slideshowPlaying && items.size > 1 && viewerError == null) {
      delay(slideshowConfig.intervalSeconds * 1000L)
      if (currentIndex < items.lastIndex) {
        onChangeIndex(currentIndex + 1)
      } else if (slideshowConfig.loop) {
        onChangeIndex(0)
      } else {
        onSetSlideshowPlaying(false)
        showInfoOverlay = true
        overlayTrigger += 1
      }
    }
  }

  // Passage automatique propre à la photo suivante en cas d'erreur de chargement/décodage
  // (évite tout blocage et stoppe si toute la liste est en échec)
  LaunchedEffect(item.id, viewerError, consecutiveErrors, items.size) {
    val err = viewerError ?: return@LaunchedEffect
    if (items.size <= 1) return@LaunchedEffect
    if (consecutiveErrors >= items.size) {
      PhotoCastLog.warn("Visionneuse TV", "Arrêt auto-passage : toutes les photos ont échoué ($err).")
      return@LaunchedEffect
    }
    delay(2_500L)
    if (currentIndex < items.lastIndex) {
      onChangeIndex(currentIndex + 1)
    } else if (isSlideshow && slideshowConfig.loop) {
      onChangeIndex(0)
    }
  }

  LaunchedEffect(item.id, tvWidth, tvHeight) {
    viewerError = null
    try {
      // 1) Miniature échantillonnée instantanée (Dispatchers.IO)
      val thumbBitmap = withContext(Dispatchers.IO) {
        val thumbBytes = runCatching {
          mediaClient.fetchThumbnail(item, 360, 240).bytes
        }.getOrNull() ?: return@withContext null
        ensureActive()
        TvBitmapDecoder.decodeSampled(thumbBytes, maxWidth = 360, maxHeight = 240)
      }
      if (thumbBitmap != null && displayedBitmap == null) {
        displayedBitmap = thumbBitmap
      }

      // 2) Photo adaptée à la résolution TV (max 1920×1080 ou 3840×2160 sur TV 4K)
      if (item.type == MediaType.PHOTO) {
        ensureActive()
        val decodedFull = withContext(Dispatchers.IO) {
          val fullBytes = mediaClient.fetchPhoto(item, maxWidth = tvWidth, maxHeight = tvHeight).bytes
          ensureActive()
          TvBitmapDecoder.decodeSampled(fullBytes, maxWidth = tvWidth, maxHeight = tvHeight)
        }
        if (decodedFull != null) {
          displayedBitmap = decodedFull
          consecutiveErrors = 0
        } else {
          consecutiveErrors += 1
          val msg = "Format d’image illisible (${item.displayName})."
          PhotoCastLog.warn("Visionneuse TV", msg)
          viewerError = msg
        }
      }

      // 3) Préchargement borné : 1 photo suivante + 1 précédente
      prefetcher.prefetchAround(items, currentIndex, tvWidth, tvHeight)
    } catch (cancel: CancellationException) {
      throw cancel
    } catch (err: Throwable) {
      consecutiveErrors += 1
      val msg = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
      PhotoCastLog.error("Visionneuse TV", "Échec chargement ${item.displayName}", err)
      viewerError = msg
    }
  }

  val activeTransition = if (isSlideshow) slideshowConfig.transition else SlideshowTransition.FADE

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
              if (isSlideshow) {
                onSetSlideshowPlaying(!slideshowPlaying)
                showInfoOverlay = true
                overlayTrigger += 1
              } else if (showInfoOverlay) {
                showInfoOverlay = false
                overlayStatusToast = null
              } else {
                showInfoOverlay = true
                overlayTrigger += 1
              }
              true
            }
            Key.DirectionUp -> {
              val willBeFav = !isFavorite
              onToggleFavorite()
              overlayStatusToast = if (willBeFav) favAddedMsg else favRemovedMsg
              showInfoOverlay = true
              overlayTrigger += 1
              true
            }
            Key.DirectionRight -> {
              if (items.size > 1) {
                val next = if (isSlideshow && slideshowConfig.loop) {
                  (currentIndex + 1) % items.size
                } else {
                  (currentIndex + 1).coerceAtMost(items.lastIndex)
                }
                if (next != currentIndex) onChangeIndex(next)
                if (showInfoOverlay) overlayTrigger += 1
              }
              true
            }
            Key.DirectionLeft -> {
              if (items.size > 1) {
                val prev = if (isSlideshow && slideshowConfig.loop) {
                  (currentIndex - 1 + items.size) % items.size
                } else {
                  (currentIndex - 1).coerceAtLeast(0)
                }
                if (prev != currentIndex) onChangeIndex(prev)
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
    val transitionState = Triple(item.id, displayedBitmap, viewerError)
    AnimatedContent(
      targetState = transitionState,
      transitionSpec = {
        val dir = if (targetState.first >= initialState.first) 1 else -1
        when (activeTransition) {
          SlideshowTransition.NONE -> fadeIn(tween(0)) togetherWith fadeOut(tween(0))
          SlideshowTransition.SLIDE -> (
            slideInHorizontally(tween(620)) { w -> w * dir } + fadeIn(tween(420))
            ) togetherWith (
            slideOutHorizontally(tween(620)) { w -> -w * dir } + fadeOut(tween(380))
            )
          SlideshowTransition.CUBE -> (
            slideInHorizontally(tween(720)) { w -> w * dir } +
              scaleIn(tween(720), initialScale = 0.86f) +
              fadeIn(tween(520))
            ) togetherWith (
            slideOutHorizontally(tween(720)) { w -> -w * dir } +
              fadeOut(tween(520))
            )
          SlideshowTransition.KEN_BURNS -> fadeIn(tween(780)) togetherWith fadeOut(tween(680))
          SlideshowTransition.FADE -> fadeIn(tween(if (isSlideshow) 640 else 180)) togetherWith
            fadeOut(tween(if (isSlideshow) 520 else 160))
        }
      },
      contentKey = { it.first },
      label = "viewer_photo_transition",
      modifier = Modifier.fillMaxSize(),
    ) { (slideId, bmp, err) ->
      if (bmp != null) {
        val kenBurnsProgress = remember(slideId, activeTransition, slideshowConfig.intervalSeconds) {
          Animatable(0f)
        }
        LaunchedEffect(slideId, activeTransition, slideshowPlaying) {
          if (activeTransition == SlideshowTransition.KEN_BURNS && slideshowPlaying) {
            kenBurnsProgress.animateTo(
              targetValue = 1f,
              animationSpec = tween(
                durationMillis = (slideshowConfig.intervalSeconds * 1000).coerceAtLeast(3000),
                easing = LinearEasing,
              ),
            )
          }
        }
        val panSign = if ((slideId % 2L) == 0L) 1f else -1f
        val isCube = activeTransition == SlideshowTransition.CUBE
        Image(
          bitmap = bmp.asImageBitmap(),
          contentDescription = item.displayName,
          contentScale = if (activeTransition == SlideshowTransition.KEN_BURNS) ContentScale.Crop else ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
              if (activeTransition == SlideshowTransition.KEN_BURNS) {
                val p = kenBurnsProgress.value
                val z = 1.0f + 0.12f * p
                scaleX = z
                scaleY = z
                translationX = panSign * 28f * p
                translationY = -14f * p
              }
              if (isCube) {
                cameraDistance = 16f * density
              }
            },
        )
      } else if (err != null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text(
            text = if (items.size > 1 && consecutiveErrors < items.size) {
              stringResource(id = R.string.tv_viewer_skipping_error, err)
            } else {
              stringResource(id = R.string.tv_viewer_error, err)
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.tertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 48.dp),
          )
        }
      } else {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black))
      }
    }

    AnimatedVisibility(
      visible = showInfoOverlay,
      enter = fadeIn(animationSpec = tween(durationMillis = 180)),
      exit = fadeOut(animationSpec = tween(durationMillis = 350)),
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .testTag("tv_viewer_info_overlay"),
    ) {
      val dateLabel = remember(item.dateTakenMillis) { formatFrenchDate(item.dateTakenMillis) }
      val transitionLabel = stringResource(id = slideshowConfig.transition.labelRes())
      val metaParts = buildList {
        if (isSlideshow) {
          add(
            stringResource(
              id = if (slideshowPlaying) R.string.tv_badge_slideshow else R.string.tv_badge_slideshow_paused,
            )
          )
          add("${slideshowConfig.intervalSeconds} s • $transitionLabel")
          if (musicInfo.available) {
            add(
              stringResource(
                id = if (slideshowConfig.musicEnabled) R.string.tv_ss_music_active else R.string.tv_ss_music_muted,
              )
            )
          }
        }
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
              colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f)),
            )
          )
          .padding(horizontal = 40.dp, vertical = 28.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
              contentDescription = stringResource(id = R.string.tv_badge_favorite),
              tint = if (isFavorite) TvFavoriteRose else Color.White.copy(alpha = 0.72f),
              modifier = Modifier.size(24.dp),
            )
            Text(
              text = item.displayName,
              style = MaterialTheme.typography.headlineSmall,
              color = Color.White,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            val toast = overlayStatusToast
            if (toast != null) {
              Text(
                text = toast,
                style = MaterialTheme.typography.labelLarge,
                color = TvFavoriteRose,
              )
            }
          }
          Text(
            text = metaParts.joinToString("  •  "),
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.88f),
          )
          Text(
            text = stringResource(
              id = if (isSlideshow) R.string.tv_slideshow_hint else R.string.tv_viewer_hint,
            ),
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
  cacheMaxBytes: Long,
  modifier: Modifier = Modifier,
) {
  val cacheMb = cacheUsedBytes / (1024.0 * 1024.0)
  val cacheMaxMb = cacheMaxBytes / (1024.0 * 1024.0)
  Surface(
    colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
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
        text = stringResource(
          id = R.string.tv_metrics_cache,
          String.format(Locale.FRANCE, "%.1f", cacheMb).replace(',', '.').toDoubleOrNull() ?: cacheMb,
          String.format(Locale.FRANCE, "%.1f", cacheMaxMb).replace(',', '.').toDoubleOrNull() ?: cacheMaxMb,
        ),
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
