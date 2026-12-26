package com.photocast.phone.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.photocast.phone.MainActivity
import com.photocast.phone.R
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.media.PhoneMediaServer
import com.photocast.shared.media.RemoteCommand
import com.photocast.shared.media.RemoteCommandMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Service de premier plan hébergeant le serveur HTTPS local de PhotoCast.
 *
 * Permet de maintenir le partage actif lorsque l'écran est éteint ou que
 * l'application passe en arrière-plan, avec une notification persistante
 * disposant d'un bouton « Arrêter ».
 */
class PhotoCastServerService : Service() {

  private var wakeLock: PowerManager.WakeLock? = null
  private var wifiLock: WifiManager.WifiLock? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_STOP -> {
        PhotoCastLog.info("Service", "Arrêt demandé depuis la notification.")
        releasePowerLocks()
        stopActiveServer()
        onStopRequestedFromNotification?.invoke()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        return START_NOT_STICKY
      }
      ACTION_START, null -> {
        val tvName = intent?.getStringExtra(EXTRA_TV_NAME).orEmpty().ifBlank { "Google TV" }
        val notification = buildNotification(tvName)
        runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
              this,
              NOTIFICATION_ID,
              notification,
              ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
          } else {
            startForeground(NOTIFICATION_ID, notification)
          }
          acquirePowerLocks()
          _isRunning.value = true
          PhotoCastLog.info("Service", "Service de premier plan actif pour $tvName (Wi-Fi maintenu éveillé).")
        }.onFailure { err ->
          PhotoCastLog.error("Service", "Impossible de démarrer la notification de service", err)
          releasePowerLocks()
          _isRunning.value = false
        }
      }
    }
    return START_NOT_STICKY
  }

  override fun onTimeout(startId: Int, fgsType: Int) {
    PhotoCastLog.warn(
      "Service",
      "Délai maximal du service de premier plan atteint (type=$fgsType) — arrêt propre du partage.",
    )
    releasePowerLocks()
    stopActiveServer()
    onStopRequestedFromNotification?.invoke()
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    _isRunning.value = false
    showTimeoutNotification()
    stopSelf(startId)
  }

  override fun onDestroy() {
    releasePowerLocks()
    _isRunning.value = false
    super.onDestroy()
  }

  private fun acquirePowerLocks() {
    if (wakeLock?.isHeld != true) {
      runCatching {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PhotoCast::MediaServerWakeLock")?.apply {
          setReferenceCounted(false)
          // Durée max de sécurité : 4 heures (renouvelée à chaque redémarrage de partage)
          acquire(4L * 60L * 60L * 1000L)
        }
      }.onFailure { err ->
        PhotoCastLog.warn("Service", "WakeLock non obtenu : ${err.message ?: err.javaClass.simpleName}")
      }
    }

    if (wifiLock?.isHeld != true) {
      runCatching {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
          @Suppress("DEPRECATION")
          WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wm?.createWifiLock(mode, "PhotoCast::MediaServerWifiLock")?.apply {
          setReferenceCounted(false)
          acquire()
        }
      }.onFailure { err ->
        PhotoCastLog.warn("Service", "WifiLock non obtenu : ${err.message ?: err.javaClass.simpleName}")
      }
    }
  }

  private fun releasePowerLocks() {
    runCatching {
      if (wifiLock?.isHeld == true) wifiLock?.release()
    }
    wifiLock = null
    runCatching {
      if (wakeLock?.isHeld == true) wakeLock?.release()
    }
    wakeLock = null
  }

  private fun buildNotification(tvName: String): Notification {
    ensureChannel()

    val openIntent = Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openPendingIntent = PendingIntent.getActivity(
      this,
      1,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val stopIntent = Intent(this, PhotoCastServerService::class.java).apply {
      action = ACTION_STOP
    }
    val stopPendingIntent = PendingIntent.getService(
      this,
      2,
      stopIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_upload_done)
      .setContentTitle(getString(R.string.notif_channel_title))
      .setContentText(getString(R.string.notif_sharing_text, tvName))
      .setContentIntent(openPendingIntent)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .addAction(
        android.R.drawable.ic_menu_close_clear_cancel,
        getString(R.string.notif_action_stop),
        stopPendingIntent,
      )
      .build()
  }

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java) ?: return
      val existing = manager.getNotificationChannel(CHANNEL_ID)
      if (existing == null) {
        val channel = NotificationChannel(
          CHANNEL_ID,
          getString(R.string.notif_channel_name),
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = getString(R.string.notif_channel_desc)
          setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
      }
    }
  }

  private fun showTimeoutNotification() {
    runCatching {
      ensureChannel()
      val openIntent = Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
      val openPendingIntent = PendingIntent.getActivity(
        this,
        3,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      val notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_warning)
        .setContentTitle(getString(R.string.notif_timeout_title))
        .setContentText(getString(R.string.notif_timeout_text))
        .setStyle(NotificationCompat.BigTextStyle().bigText(getString(R.string.notif_timeout_text)))
        .setContentIntent(openPendingIntent)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()
      val manager = getSystemService(NotificationManager::class.java)
      manager?.notify(TIMEOUT_NOTIFICATION_ID, notification)
    }.onFailure { err ->
      PhotoCastLog.warn("Service", "Notification de fin de délai non affichée : ${err.message ?: err.javaClass.simpleName}")
    }
  }

  companion object {
    const val CHANNEL_ID = "photocast_sharing"
    const val NOTIFICATION_ID = 4101
    const val TIMEOUT_NOTIFICATION_ID = 4102
    const val ACTION_START = "com.photocast.phone.action.START_SHARING"
    const val ACTION_STOP = "com.photocast.phone.action.STOP_SHARING"
    const val EXTRA_TV_NAME = "extra_tv_name"

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    @Volatile
    private var activeServer: PhoneMediaServer? = null

    @Volatile
    private var onStopRequestedFromNotification: (() -> Unit)? = null

    fun attachStopCallback(callback: (() -> Unit)?) {
      onStopRequestedFromNotification = callback
    }

    fun startWithServer(context: Context, server: PhoneMediaServer, tvName: String): Int {
      stopActiveServer()
      val port = server.start()
      activeServer = server
      val intent = Intent(context, PhotoCastServerService::class.java).apply {
        action = ACTION_START
        putExtra(EXTRA_TV_NAME, tvName)
      }
      runCatching {
        ContextCompat.startForegroundService(context, intent)
      }.onFailure { err ->
        PhotoCastLog.error("Service", "Erreur au lancement du foreground service", err)
      }
      return port
    }

    fun broadcastCommand(command: RemoteCommand) {
      activeServer?.broadcastCommand(command)
    }

    fun broadcastCommandMessage(message: RemoteCommandMessage) {
      activeServer?.broadcastCommandMessage(message)
    }

    fun currentPort(): Int = activeServer?.listeningPort ?: -1

    fun stopActiveServer() {
      val server = activeServer
      activeServer = null
      if (server != null) {
        runCatching { server.broadcastCommand(RemoteCommand.DISCONNECT) }
        runCatching { server.stop() }
      }
    }

    fun stopServiceAndServer(context: Context) {
      stopActiveServer()
      val intent = Intent(context, PhotoCastServerService::class.java).apply {
        action = ACTION_STOP
      }
      runCatching {
        context.stopService(intent)
      }
      _isRunning.value = false
    }
  }
}
