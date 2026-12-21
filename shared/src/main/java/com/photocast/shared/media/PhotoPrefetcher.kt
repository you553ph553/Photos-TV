package com.photocast.shared.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Précharge la photo précédente et les 3 suivantes autour de l'index affiché,
 * tout en annulant immédiatement les préchargements devenus inutiles.
 */
class PhotoPrefetcher(
  private val client: TvMediaClient,
  private val scope: CoroutineScope,
) {

  private var activePrefetchJob: Job? = null

  fun prefetchAround(
    items: List<MediaItem>,
    currentIndex: Int,
    tvWidth: Int,
    tvHeight: Int,
  ) {
    activePrefetchJob?.cancel()
    client.cancelByTagPrefix("photo_prefetch_")

    val targets = buildList {
      // Ordre de priorité : suivante immédiate, +2, +3, puis précédente
      for (offset in listOf(1, 2, 3, -1)) {
        val idx = currentIndex + offset
        if (idx in items.indices) {
          val candidate = items[idx]
          if (candidate.type == MediaType.PHOTO) {
            add(candidate)
          }
        }
      }
    }

    if (targets.isEmpty()) return

    activePrefetchJob = scope.launch {
      for (item in targets) {
        runCatching {
          client.fetchPhoto(
            item = item,
            maxWidth = tvWidth,
            maxHeight = tvHeight,
            isPrefetch = true,
          )
        }
      }
    }
  }

  fun cancelAll() {
    activePrefetchJob?.cancel()
    activePrefetchJob = null
  }
}
