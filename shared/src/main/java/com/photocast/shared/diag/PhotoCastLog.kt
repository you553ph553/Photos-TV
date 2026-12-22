package com.photocast.shared.diag

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LogLevel {
  INFO,
  WARN,
  ERROR,
}

data class LogEntry(
  val id: Long,
  val timestampMillis: Long,
  val level: LogLevel,
  val source: String,
  val message: String,
) {
  fun formattedTime(): String {
    val fmt = SimpleDateFormat("HH:mm:ss", Locale.FRANCE)
    return fmt.format(Date(timestampMillis))
  }
}

/**
 * Journal de diagnostic en mémoire (tampon circulaire de 200 entrées).
 *
 * Sécurité : aucune donnée sensible (jeton de session, code à 6 chiffres,
 * clé privée) ne doit être journalisée. [sanitize] masque automatiquement
 * tout motif de jeton ou d'en-tête d'autorisation.
 */
object PhotoCastLog {
  private const val MAX_ENTRIES = 200

  private val lock = Any()
  private var nextId = 1L
  private val buffer = ArrayDeque<LogEntry>(MAX_ENTRIES)

  private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
  val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

  private val tokenHeaderRegex = Regex("(?i)(X-PhotoCast-Token\\s*[:=]\\s*)([^\\s,;]+)")
  private val tokenQueryRegex = Regex("(?i)([?&](?:token|sessionToken|code)=)([^&\\s]+)")
  private val bearerRegex = Regex("(?i)(Bearer\\s+)([^\\s,;]+)")
  private val secretPairRegex = Regex("(?i)((?:sessionToken|token|secret|password|pin)\\s*[:=]\\s*)([^\\s,;\"']+)")
  private val pairingCodeRegex = Regex("(?i)(code\\s*[:=]\\s*)(\\d{4,8})")

  fun info(source: String, message: String) {
    record(LogLevel.INFO, source, message)
  }

  fun warn(source: String, message: String) {
    record(LogLevel.WARN, source, message)
  }

  fun error(source: String, message: String, throwable: Throwable? = null) {
    val detail = if (throwable != null) {
      val reason = throwable.message?.takeIf { it.isNotBlank() } ?: throwable.javaClass.simpleName
      "$message — $reason"
    } else {
      message
    }
    record(LogLevel.ERROR, source, detail)
  }

  fun formatThrowableTrace(throwable: Throwable, maxFrames: Int = 10): String {
    val head = "${throwable.javaClass.simpleName}: ${throwable.message?.takeIf { it.isNotBlank() } ?: "sans message"}"
    val frames = throwable.stackTrace
      .take(maxFrames)
      .joinToString("\n") { "  at ${it.className}.${it.methodName}(${it.fileName ?: "?"}:${it.lineNumber})" }
    return sanitize(if (frames.isNotEmpty()) "$head\n$frames" else head).take(1200)
  }

  fun recordCrash(source: String, message: String) {
    record(LogLevel.ERROR, source, message, maxLength = 1200)
  }

  fun restoreEntries(persisted: List<LogEntry>) {
    if (persisted.isEmpty()) return
    synchronized(lock) {
      for (entry in persisted.sortedBy { it.timestampMillis }) {
        if (buffer.size >= MAX_ENTRIES) {
          buffer.removeFirst()
        }
        buffer.addLast(
          entry.copy(
            id = nextId++,
            source = entry.source.take(24),
            message = sanitize(entry.message).take(1200),
          )
        )
      }
      _entries.value = buffer.toList().asReversed()
    }
  }

  fun clear() {
    synchronized(lock) {
      buffer.clear()
      _entries.value = emptyList()
    }
  }

  fun sanitize(raw: String): String {
    var out = raw
    out = tokenHeaderRegex.replace(out, "$1[MASQUÉ]")
    out = tokenQueryRegex.replace(out, "$1[MASQUÉ]")
    out = bearerRegex.replace(out, "$1[MASQUÉ]")
    out = secretPairRegex.replace(out, "$1[MASQUÉ]")
    out = pairingCodeRegex.replace(out, "$1[MASQUÉ]")
    return out
  }

  private fun record(level: LogLevel, source: String, rawMessage: String, maxLength: Int = if (level == LogLevel.ERROR) 1200 else 280) {
    val safeMessage = sanitize(rawMessage).take(maxLength)
    synchronized(lock) {
      if (buffer.size >= MAX_ENTRIES) {
        buffer.removeFirst()
      }
      val entry = LogEntry(
        id = nextId++,
        timestampMillis = System.currentTimeMillis(),
        level = level,
        source = source.take(24),
        message = safeMessage,
      )
      buffer.addLast(entry)
      // Ordre antéchronologique pour lecture immédiate dans l'écran Journal
      _entries.value = buffer.toList().asReversed()
    }
  }
}
