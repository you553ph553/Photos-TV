package com.photocast.shared.media

/**
 * Cache LRU strictement en mémoire, plafonné en octets.
 * Zéro persistance disque. Vidé immédiatement à la déconnexion ou fermeture.
 */
class MediaMemoryCache(private val maxBytes: Int) {

  private val entries = object : LinkedHashMap<String, ByteArray>(32, 0.75f, true) {}
  private var currentBytes: Long = 0L

  @Synchronized
  fun get(key: String): ByteArray? = entries[key]

  @Synchronized
  fun put(key: String, value: ByteArray) {
    if (value.size > maxBytes) return
    val previous = entries.put(key, value)
    if (previous != null) {
      currentBytes -= previous.size
    }
    currentBytes += value.size
    evictIfNeeded()
  }

  @Synchronized
  fun contains(key: String): Boolean = entries.containsKey(key)

  @Synchronized
  fun sizeBytes(): Long = currentBytes

  @Synchronized
  fun count(): Int = entries.size

  @Synchronized
  fun clear() {
    entries.clear()
    currentBytes = 0L
  }

  private fun evictIfNeeded() {
    val iterator = entries.entries.iterator()
    while (currentBytes > maxBytes && iterator.hasNext()) {
      val eldest = iterator.next()
      currentBytes -= eldest.value.size
      iterator.remove()
    }
  }
}
