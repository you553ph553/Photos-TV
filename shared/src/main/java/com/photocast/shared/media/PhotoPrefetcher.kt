package com.photocast.shared.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Précharge uniquement 1 photo suivante et 1 photo précédente autour de l'index affiché,
 * sur Dispatchers.IO, en annulant immédiatement tout préchargement devenu inutile.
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
      // Ordre de priorité strict : 1 photo suivante, puis 1 photo précédente.
      for (offset in listOf(1, -1)) {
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

    activePrefetchJob = scope.launch(Dispatchers.IO) {
      for (item in targets) {
        ensureActive()
        try {
          client.fetchPhoto(
            item = item,
            maxWidth = tvWidth,
            maxHeight = tvHeight,
            isPrefetch = true,
          )
        } catch (cancel: CancellationException) {
          throw cancel
        } catch (_: Throwable) {
          // Échec de préchargement non bloquant
        }
      }
    }
  }

  fun cancelAll() {
    activePrefetchJob?.cancel()
    activePrefetchJob = null
    client.cancelByTagPrefix("photo_prefetch_")
  }
}
