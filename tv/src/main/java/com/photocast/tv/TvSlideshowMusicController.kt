package com.photocast.tv

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.media.MusicTrackInfo
import com.photocast.shared.media.TvMediaClient

/**
 * Lecteur audio de fond pour le diaporama TV (Media3 ExoPlayer sur TLS 1.3 épinglé).
 * - Se met automatiquement en pause pendant la lecture d'une vidéo ou quand le diaporama est en pause.
 * - Recharge proprement la piste si l'utilisateur change de musique sur le téléphone.
 * - Libéré immédiatement à la fermeture du diaporama.
 */
@OptIn(UnstableApi::class)
@Composable
fun SlideshowMusicEffect(
  mediaClient: TvMediaClient,
  musicInfo: MusicTrackInfo,
  shouldPlay: Boolean,
  volume: Float = 0.8f,
) {
  val context = LocalContext.current
  val audioPlayer = remember(mediaClient) {
    val dataSourceFactory = OkHttpDataSource.Factory(mediaClient.httpClient)
      .setDefaultRequestProperties(mediaClient.authHeaders())
    val audioAttributes = AudioAttributes.Builder()
      .setUsage(C.USAGE_MEDIA)
      .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
      .build()
    ExoPlayer.Builder(context)
      .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
      .setAudioAttributes(audioAttributes, false)
      .build()
      .apply {
        repeatMode = Player.REPEAT_MODE_ONE
      }
  }

  LaunchedEffect(volume, audioPlayer) {
    audioPlayer.volume = volume.coerceIn(0f, 1f)
  }

  DisposableEffect(audioPlayer) {
    val listener = object : Player.Listener {
      override fun onPlayerError(error: PlaybackException) {
        PhotoCastLog.warn("Musique TV", "Erreur lecture musique : ${error.errorCodeName}")
      }
    }
    audioPlayer.addListener(listener)
    onDispose {
      audioPlayer.removeListener(listener)
      audioPlayer.release()
    }
  }

  LaunchedEffect(musicInfo.available, musicInfo.version, audioPlayer) {
    if (musicInfo.available) {
      val url = "${mediaClient.musicUrl()}?v=${musicInfo.version}"
      audioPlayer.setMediaItem(Media3Item.fromUri(url))
      audioPlayer.prepare()
      PhotoCastLog.info("Musique TV", "Piste chargée : ${musicInfo.displayName}")
    } else {
      audioPlayer.stop()
      audioPlayer.clearMediaItems()
    }
  }

  LaunchedEffect(shouldPlay, musicInfo.available, audioPlayer) {
    if (shouldPlay && musicInfo.available) {
      audioPlayer.play()
    } else {
      audioPlayer.pause()
    }
  }
}
