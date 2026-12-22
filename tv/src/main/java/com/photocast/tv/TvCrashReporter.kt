package com.photocast.tv

import android.content.Context
import com.photocast.shared.diag.LogEntry
import com.photocast.shared.diag.LogLevel
import com.photocast.shared.diag.PhotoCastLog
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * Gestionnaire d'exceptions global TV.
 * Enregistre la trace nettoyée (sans jeton ni code à 6 chiffres) dans le Journal
 * en mémoire ET dans un stockage privé local minimal pour qu'elle reste visible
 * après un redémarrage consécutif à un plantage.
 */
object TvCrashReporter {
  private const val PREFS_NAME = "photocast_tv_diag"
  private const val KEY_CRASH_LOGS = "crash_logs_json"
  private const val MAX_PERSISTED_CRASHES = 5

  private val installed = AtomicBoolean(false)

  fun install(context: Context) {
    val appContext = context.applicationContext
    restorePersistedCrashes(appContext)
    if (!installed.compareAndSet(false, true)) return

    val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
      runCatching {
        val trace = PhotoCastLog.formatThrowableTrace(throwable, maxFrames = 12)
        val message = "[${thread.name}] $trace"
        PhotoCastLog.recordCrash("Crash TV", message)
        persistCrash(appContext, message)
      }
      previousHandler?.uncaughtException(thread, throwable)
    }
  }

  fun clearPersistedCrashes(context: Context) {
    runCatching {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .remove(KEY_CRASH_LOGS)
        .apply()
    }
  }

  private fun persistCrash(context: Context, rawMessage: String) {
    val safeMessage = PhotoCastLog.sanitize(rawMessage).take(1200)
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val array = runCatching {
      JSONArray(prefs.getString(KEY_CRASH_LOGS, "[]") ?: "[]")
    }.getOrDefault(JSONArray())

    val entries = mutableListOf<JSONObject>()
    for (i in 0 until array.length()) {
      array.optJSONObject(i)?.let { entries.add(it) }
    }
    entries.add(
      JSONObject()
        .put("ts", System.currentTimeMillis())
        .put("msg", safeMessage)
    )
    val trimmed = entries.takeLast(MAX_PERSISTED_CRASHES)
    val out = JSONArray()
    trimmed.forEach { out.put(it) }

    // commit() synchrone indispensable juste avant la fin du processus
    prefs.edit().putString(KEY_CRASH_LOGS, out.toString()).commit()
  }

  private fun restorePersistedCrashes(context: Context) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val raw = prefs.getString(KEY_CRASH_LOGS, null) ?: return
    val restored = runCatching {
      val array = JSONArray(raw)
      buildList {
        for (i in 0 until array.length()) {
          val obj = array.optJSONObject(i) ?: continue
          val ts = obj.optLong("ts", System.currentTimeMillis())
          val msg = obj.optString("msg", "").takeIf { it.isNotBlank() } ?: continue
          add(
            LogEntry(
              id = 0L,
              timestampMillis = ts,
              level = LogLevel.ERROR,
              source = "Crash TV",
              message = PhotoCastLog.sanitize(msg),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
    PhotoCastLog.restoreEntries(restored)
  }
}
