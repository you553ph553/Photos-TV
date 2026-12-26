package com.photocast.tv

import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.media.MediaItem
import com.photocast.shared.media.TvMediaClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

enum class RemotePlaybackAction {
  PLAY,
  PAUSE,
}

/**
 * Lecteur vidéo plein écran immersif pour Android TV / Google TV (Media3 ExoPlayer).
 * - Utilise le même client OkHttp TLS 1.3 épinglé + X-PhotoCast-Token (streaming HTTP Range 206).
 * - Fond noir pur sans bordure, aucune barre système.
 * - Overlay minimal affiché sur OK / Seek / Pause, masqué automatiquement après 3 s en lecture.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvFullscreenVideoPlayer(
  item: MediaItem,
  currentIndex: Int,
  totalCount: Int,
  mediaClient: TvMediaClient,
  remotePlaybackSignal: Pair<Int, RemotePlaybackAction>?,
  autoAdvanceOnEnd: Boolean = false,
  isSlideshow: Boolean = false,
  onToggleSlideshowPlaying: ((Boolean) -> Unit)? = null,
  onVideoEnded: () -> Unit = {},
  onPreviousItem: () -> Unit,
  onNextItem: () -> Unit,
  onClose: () -> Unit,
) {
  val context = LocalContext.current
  val rootFocus = remember { FocusRequester() }
  val retryFocus = remember { FocusRequester() }

  var isPlaying by remember(item.id) { mutableStateOf(true) }
  var isBuffering by remember(item.id) { mutableStateOf(true) }
  var hasRenderedFirstFrame by remember(item.id) { mutableStateOf(false) }
  var errorMessage by remember(item.id) { mutableStateOf<String?>(null) }
  var positionMs by remember(item.id) { mutableLongStateOf(0L) }
  var durationMs by remember(item.id) { mutableLongStateOf(item.durationMillis.coerceAtLeast(0L)) }

  var showOverlay by remember(item.id) { mutableStateOf(false) }
  var overlayTrigger by remember(item.id) { mutableIntStateOf(0) }
  var currentClockText by remember { mutableStateOf("") }

  val currentAutoAdvance by rememberUpdatedState(autoAdvanceOnEnd)
  val currentOnVideoEnded by rememberUpdatedState(onVideoEnded)
  val currentErrorMessage by rememberUpdatedState(errorMessage)
  val currentItemId by rememberUpdatedState(item.id)
  val currentIsSlideshow by rememberUpdatedState(isSlideshow)

  val exoPlayer = remember(mediaClient) {
    val dataSourceFactory = OkHttpDataSource.Factory(mediaClient.httpClient)
      .setDefaultRequestProperties(mediaClient.authHeaders())
    val audioAttributes = AudioAttributes.Builder()
      .setUsage(C.USAGE_MEDIA)
      .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
      .build()
    ExoPlayer.Builder(context)
      .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
      .setAudioAttributes(audioAttributes, true)
      .setHandleAudioBecomingNoisy(true)
      .build()
  }

  fun revealOverlay() {
    showOverlay = true
    overlayTrigger += 1
  }

  fun seekBy(deltaMs: Long) {
    val maxDuration = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
    val current = exoPlayer.currentPosition.coerceAtLeast(0L)
    val target = if (maxDuration > 0L) {
      (current + deltaMs).coerceIn(0L, maxDuration)
    } else {
      (current + deltaMs).coerceAtLeast(0L)
    }
    exoPlayer.seekTo(target)
    positionMs = target
    revealOverlay()
  }

  fun retryPlayback() {
    errorMessage = null
    isBuffering = true
    hasRenderedFirstFrame = false
    val videoUrl = mediaClient.videoUrl(item.id)
    PhotoCastLog.info("Lecteur vidéo", "Nouvelle tentative : ${item.displayName}")
    exoPlayer.setMediaItem(
      Media3Item.Builder()
        .setUri(videoUrl)
        .setMediaId(item.id.toString())
        .build()
    )
    exoPlayer.prepare()
    exoPlayer.playWhenReady = true
  }

  DisposableEffect(exoPlayer) {
    val listener = object : Player.Listener {
      override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
          Player.STATE_BUFFERING -> isBuffering = true
          Player.STATE_READY -> {
            isBuffering = false
            val dur = exoPlayer.duration
            if (dur > 0L && dur != C.TIME_UNSET) {
              durationMs = dur
            }
          }
          Player.STATE_ENDED -> {
            isBuffering = false
            isPlaying = false
            if (currentAutoAdvance && currentErrorMessage == null) {
              PhotoCastLog.info("Lecteur vidéo", "Fin de vidéo id=$currentItemId — passage automatique à la suivante.")
              currentOnVideoEnded()
            } else {
              revealOverlay()
            }
          }
          Player.STATE_IDLE -> {
            isBuffering = false
          }
        }
      }

      override fun onIsPlayingChanged(playing: Boolean) {
        isPlaying = playing
        if (!playing && currentErrorMessage == null && !currentIsSlideshow) {
          revealOverlay()
        }
      }

      override fun onRenderedFirstFrame() {
        hasRenderedFirstFrame = true
      }

      override fun onPlayerError(error: PlaybackException) {
        isBuffering = false
        isPlaying = false
        val friendly = formatPlayerError(error)
        errorMessage = friendly
        PhotoCastLog.error("Lecteur vidéo", "Erreur lecture id=$currentItemId : $friendly", error)
      }
    }
    exoPlayer.addListener(listener)
    onDispose {
      exoPlayer.removeListener(listener)
      exoPlayer.release()
      PhotoCastLog.info("Lecteur vidéo", "Lecteur libéré.")
    }
  }

  LaunchedEffect(item.id, exoPlayer) {
    errorMessage = null
    isBuffering = true
    hasRenderedFirstFrame = false
    positionMs = 0L
    durationMs = item.durationMillis.coerceAtLeast(0L)
    showOverlay = false

    val videoUrl = mediaClient.videoUrl(item.id)
    PhotoCastLog.info("Lecteur vidéo", "Ouverture vidéo id=${item.id} (${item.displayName})")
    exoPlayer.setMediaItem(
      Media3Item.Builder()
        .setUri(videoUrl)
        .setMediaId(item.id.toString())
        .build()
    )
    exoPlayer.prepare()
    exoPlayer.playWhenReady = true
    rootFocus.requestFocus()
  }

  // Commandes Play/Pause provenant de la télécommande téléphone via WebSocket
  var lastHandledSignalId by remember { mutableIntStateOf(remotePlaybackSignal?.first ?: 0) }
  LaunchedEffect(remotePlaybackSignal) {
    val signal = remotePlaybackSignal ?: return@LaunchedEffect
    if (signal.first == lastHandledSignalId) return@LaunchedEffect
    lastHandledSignalId = signal.first
    when (signal.second) {
      RemotePlaybackAction.PLAY -> {
        if (exoPlayer.playbackState == Player.STATE_ENDED) {
          exoPlayer.seekTo(0L)
        }
        exoPlayer.play()
        revealOverlay()
      }
      RemotePlaybackAction.PAUSE -> {
        exoPlayer.pause()
        revealOverlay()
      }
    }
  }

  // Mise à jour fluide de la progression pendant la lecture ou lorsque l'overlay est visible
  LaunchedEffect(exoPlayer, isPlaying, showOverlay) {
    while (true) {
      val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
      positionMs = pos
      val dur = exoPlayer.duration
      if (dur > 0L && dur != C.TIME_UNSET) {
        durationMs = dur
      }
      if (!isPlaying && !showOverlay) break
      delay(400L)
    }
  }

  // Masquage automatique après 3 s en lecture (reste visible en pause)
  LaunchedEffect(showOverlay, overlayTrigger, isPlaying) {
    if (showOverlay) {
      currentClockText = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date())
      if (isPlaying) {
        delay(3_000L)
        showOverlay = false
      }
    }
  }

  LaunchedEffect(errorMessage) {
    if (errorMessage != null) {
      retryFocus.requestFocus()
    } else {
      rootFocus.requestFocus()
    }
  }

  // En diaporama multi-médias, une vidéo illisible ne bloque pas la file : passage auto après 3 s.
  LaunchedEffect(item.id, errorMessage, autoAdvanceOnEnd, totalCount) {
    if (errorMessage != null && autoAdvanceOnEnd && totalCount > 1) {
      delay(3_000L)
      PhotoCastLog.warn("Lecteur vidéo", "Vidéo en erreur ignorée en diaporama — passage à la suivante.")
      currentOnVideoEnded()
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black)
      .focusRequester(rootFocus)
      .focusable()
      .onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (event.key) {
          Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
            if (errorMessage != null) return@onKeyEvent false
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
              exoPlayer.seekTo(0L)
              exoPlayer.play()
              onToggleSlideshowPlaying?.invoke(true)
            } else if (exoPlayer.isPlaying) {
              exoPlayer.pause()
              onToggleSlideshowPlaying?.invoke(false)
            } else {
              exoPlayer.play()
              onToggleSlideshowPlaying?.invoke(true)
            }
            revealOverlay()
            true
          }
          Key.MediaPlayPause -> {
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
              exoPlayer.seekTo(0L)
              exoPlayer.play()
              onToggleSlideshowPlaying?.invoke(true)
            } else if (exoPlayer.isPlaying) {
              exoPlayer.pause()
              onToggleSlideshowPlaying?.invoke(false)
            } else {
              exoPlayer.play()
              onToggleSlideshowPlaying?.invoke(true)
            }
            revealOverlay()
            true
          }
          Key.MediaPlay -> {
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
              exoPlayer.seekTo(0L)
            }
            exoPlayer.play()
            onToggleSlideshowPlaying?.invoke(true)
            revealOverlay()
            true
          }
          Key.MediaPause -> {
            exoPlayer.pause()
            onToggleSlideshowPlaying?.invoke(false)
            revealOverlay()
            true
          }
          Key.DirectionRight, Key.MediaFastForward -> {
            if (errorMessage != null) return@onKeyEvent false
            seekBy(10_000L)
            true
          }
          Key.DirectionLeft, Key.MediaRewind -> {
            if (errorMessage != null) return@onKeyEvent false
            seekBy(-10_000L)
            true
          }
          Key.DirectionDown, Key.MediaNext, Key.ChannelDown -> {
            onNextItem()
            true
          }
          Key.DirectionUp, Key.MediaPrevious, Key.ChannelUp -> {
            onPreviousItem()
            true
          }
          Key.Back, Key.Escape -> {
            onClose()
            true
          }
          else -> false
        }
      }
      .testTag("tv_fullscreen_video_player"),
    contentAlignment = Alignment.Center,
  ) {
    AndroidView(
      factory = { ctx ->
        PlayerView(ctx).apply {
          useController = false
          setBackgroundColor(AndroidColor.BLACK)
          setShutterBackgroundColor(AndroidColor.BLACK)
          resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
          isFocusable = false
          isFocusableInTouchMode = false
          keepScreenOn = true
          layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )
          player = exoPlayer
        }
      },
      update = { view ->
        if (view.player !== exoPlayer) {
          view.player = exoPlayer
        }
      },
      modifier = Modifier.fillMaxSize(),
    )

    // Indicateur de chargement épuré (aucun fond gris ni bordure)
    if (errorMessage == null && (isBuffering || !hasRenderedFirstFrame)) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        VideoSpinner(
          color = Color.White.copy(alpha = 0.9f),
          modifier = Modifier.size(44.dp),
        )
        Text(
          text = stringResource(id = R.string.tv_viewer_video_loading),
          style = MaterialTheme.typography.bodyLarge,
          color = Color.White.copy(alpha = 0.85f),
        )
      }
    }

    // Erreur explicite en français avec bouton Réessayer accessible au D-pad
    val errText = errorMessage
    if (errText != null) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
          .background(Color.Black.copy(alpha = 0.92f))
          .padding(horizontal = 48.dp, vertical = 32.dp)
          .testTag("tv_video_error_overlay"),
      ) {
        Icon(
          imageVector = Icons.Rounded.ErrorOutline,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.tertiary,
          modifier = Modifier.size(48.dp),
        )
        Text(
          text = stringResource(id = R.string.tv_viewer_video_error, errText),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.tertiary,
          textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
          Button(
            onClick = ::retryPlayback,
            colors = ButtonDefaults.colors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
              focusedContainerColor = MaterialTheme.colorScheme.secondary,
              focusedContentColor = MaterialTheme.colorScheme.onSecondary,
            ),
            modifier = Modifier
              .focusRequester(retryFocus)
              .testTag("tv_video_retry_button"),
          ) {
            Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(id = R.string.tv_action_retry), style = MaterialTheme.typography.labelLarge)
          }
          Button(
            onClick = onClose,
            colors = ButtonDefaults.colors(
              containerColor = MaterialTheme.colorScheme.surfaceVariant,
              contentColor = MaterialTheme.colorScheme.onBackground,
              focusedContainerColor = MaterialTheme.colorScheme.primary,
              focusedContentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier.testTag("tv_video_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(id = R.string.tv_action_back), style = MaterialTheme.typography.labelLarge)
          }
        }
      }
    }

    // Overlay de lecture affiché sur OK / Seek / Pause, masqué après 3 s en lecture
    AnimatedVisibility(
      visible = showOverlay && errorMessage == null,
      enter = fadeIn(animationSpec = tween(durationMillis = 180)),
      exit = fadeOut(animationSpec = tween(durationMillis = 320)),
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .testTag("tv_video_info_overlay"),
    ) {
      val dateLabel = remember(item.dateTakenMillis) {
        if (item.dateTakenMillis > 0L) {
          SimpleDateFormat("d MMM yyyy", Locale.FRANCE).format(Date(item.dateTakenMillis))
        } else {
          ""
        }
      }
      val statusLabel = stringResource(
        id = if (isPlaying) R.string.tv_viewer_video_playing else R.string.tv_viewer_video_paused,
      )
      val metaParts = buildList {
        add(statusLabel)
        add(stringResource(id = R.string.tv_viewer_counter, currentIndex + 1, totalCount))
        if (item.albumName.isNotBlank()) add(item.albumName)
        if (dateLabel.isNotBlank()) add(dateLabel)
        if (currentClockText.isNotBlank()) add(currentClockText)
      }
      val progress = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
      } else {
        0f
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
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = statusLabel,
              tint = Color.White,
              modifier = Modifier.size(30.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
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
                color = Color.White.copy(alpha = 0.86f),
              )
            }
            Text(
              text = "${formatDuration(positionMs)} / ${formatDuration(durationMs)}",
              style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
              color = Color.White,
            )
          }

          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(5.dp)
              .clip(RoundedCornerShape(3.dp))
              .background(Color.White.copy(alpha = 0.25f)),
          ) {
            Box(
              modifier = Modifier
                .fillMaxWidth(progress)
                .fillMaxHeight()
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.primary),
            )
          }

          Text(
            text = stringResource(
              id = if (isSlideshow) R.string.tv_viewer_video_slideshow_hint else R.string.tv_viewer_video_hint,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.65f),
          )
        }
      }
    }
  }
}

@Composable
private fun VideoSpinner(
  color: Color,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "video_spinner")
  val startAngle by transition.animateFloat(
    initialValue = 0f,
    targetValue = 360f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 900, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "video_spinner_angle",
  )
  Canvas(modifier = modifier) {
    val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
    drawCircle(
      color = color.copy(alpha = 0.22f),
      style = stroke,
    )
    drawArc(
      color = color,
      startAngle = startAngle,
      sweepAngle = 100f,
      useCenter = false,
      style = stroke,
    )
  }
}

private fun formatDuration(millis: Long): String {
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

@OptIn(UnstableApi::class)
private fun formatPlayerError(error: PlaybackException): String {
  val cause = error.cause
  return when {
    cause is HttpDataSource.InvalidResponseCodeException -> when (cause.responseCode) {
      401, 403 -> "HTTP ${cause.responseCode} : session refusée par le téléphone."
      404 -> "HTTP 404 : vidéo introuvable sur le téléphone."
      416 -> "HTTP 416 : plage vidéo refusée par le téléphone."
      else -> "HTTP ${cause.responseCode} : erreur du serveur téléphone."
    }
    error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
      error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
      error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
      "Format ou codec vidéo non pris en charge par cette TV."
    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
      error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
      "Connexion au téléphone interrompue."
    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
      "Conteneur vidéo non pris en charge."
    else -> error.errorCodeName.ifBlank { "Erreur de lecture inconnue." }
  }
}
