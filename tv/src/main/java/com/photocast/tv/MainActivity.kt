package com.photocast.tv

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.photocast.shared.PhotoCastCacheManager
import com.photocast.shared.PhotoCastConstants
import com.photocast.shared.diag.LogEntry
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.media.TvMediaClient
import com.photocast.shared.net.TvPairingServer
import com.photocast.shared.security.LocalNetworkValidator
import com.photocast.shared.security.PairingQrPayload
import com.photocast.shared.security.TvPairingState
import com.photocast.tv.net.TvNsdAdvertiser
import com.photocast.tv.ui.theme.PhotoCastTvTheme
import com.photocast.tv.ui.theme.TvEmerald
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

  private val cacheManager: PhotoCastCacheManager
    get() = (application as PhotoCastTvApp).cacheManager

  private val tvName: String by lazy {
    Build.MODEL?.take(28)?.ifBlank { "Google TV" } ?: "Google TV"
  }

  private var pairingServer: TvPairingServer? = null
  private var nsdAdvertiser: TvNsdAdvertiser? = null

  private val serverState = mutableStateOf<TvPairingState>(TvPairingState.Waiting)
  private val localAddressLabel = mutableStateOf<String?>(null)
  private val localHostState = mutableStateOf<String?>(null)
  private val localPortState = mutableIntStateOf(0)
  private val tvCertFingerprintState = mutableStateOf("")
  private var isImmersiveViewerActive: Boolean = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      window.attributes = window.attributes.apply {
        layoutInDisplayCutoutMode =
          WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
      }
    }
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    cacheManager.purgeAll()
    nsdAdvertiser = TvNsdAdvertiser(this)

    setContent {
      PhotoCastTvTheme {
        val rootView = LocalView.current
        DisposableEffect(rootView) {
          rootView.keepScreenOn = true
          onDispose {
            rootView.keepScreenOn = false
          }
        }

        val currentServer = pairingServer
        val liveState by if (currentServer != null) {
          currentServer.state.collectAsStateWithLifecycle()
        } else {
          serverState
        }

        val logEntries by PhotoCastLog.entries.collectAsStateWithLifecycle()
        var showJournal by remember { mutableStateOf(false) }
        var showUpdates by remember { mutableStateOf(false) }

        val connectedState = liveState as? TvPairingState.Connected
        val mediaHost = connectedState?.mediaHost
        val mediaPort = connectedState?.mediaPort
        val sessionToken = connectedState?.sessionToken
        val phoneFingerprint = connectedState?.phoneCertFingerprint

        val activeMediaClient = remember(
          currentServer,
          mediaHost,
          mediaPort,
          sessionToken,
          phoneFingerprint,
        ) {
          if (currentServer != null &&
            !mediaHost.isNullOrBlank() &&
            mediaPort != null &&
            !sessionToken.isNullOrBlank() &&
            !phoneFingerprint.isNullOrBlank()
          ) {
            TvMediaClient(
              identity = currentServer.identity,
              host = mediaHost,
              port = mediaPort,
              pinnedPhoneFingerprint = phoneFingerprint,
              sessionToken = sessionToken,
            )
          } else {
            null
          }
        }

        DisposableEffect(activeMediaClient) {
          val app = application as PhotoCastTvApp
          app.setMemoryTrimHandler {
            activeMediaClient?.clearCaches()
          }
          onDispose {
            app.setMemoryTrimHandler(null)
            activeMediaClient?.close()
          }
        }

        TvPairingScreen(
          tvName = tvName,
          addressLabel = localAddressLabel.value,
          localHost = localHostState.value,
          localPort = localPortState.intValue,
          tvCertFingerprint = tvCertFingerprintState.value,
          pairingState = liveState,
          mediaClient = activeMediaClient,
          logEntries = logEntries,
          showJournal = showJournal,
          showUpdates = showUpdates,
          onOpenJournal = {
            showUpdates = false
            showJournal = true
          },
          onCloseJournal = { showJournal = false },
          onOpenUpdates = {
            showJournal = false
            showUpdates = true
          },
          onCloseUpdates = { showUpdates = false },
          onClearLogs = {
            PhotoCastLog.clear()
            TvCrashReporter.clearPersistedCrashes(this@MainActivity)
          },
          onFullscreenChanged = { active ->
            isImmersiveViewerActive = active
            applyImmersiveSystemBars(active)
          },
          onDisconnect = {
            showJournal = false
            showUpdates = false
            isImmersiveViewerActive = false
            applyImmersiveSystemBars(false)
            activeMediaClient?.close()
            pairingServer?.disconnectCurrentPhone()
            cacheManager.purgeAll()
          },
        )
      }
    }
  }

  override fun onStart() {
    super.onStart()
    startLocalServer()
  }

  override fun onResume() {
    super.onResume()
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    if (isImmersiveViewerActive) {
      applyImmersiveSystemBars(true)
    }
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus && isImmersiveViewerActive) {
      applyImmersiveSystemBars(true)
    }
  }

  override fun onStop() {
    stopLocalServer()
    cacheManager.purgeAll()
    super.onStop()
  }

  override fun onDestroy() {
    stopLocalServer()
    cacheManager.purgeAll()
    super.onDestroy()
  }

  private fun applyImmersiveSystemBars(immersive: Boolean) {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    if (immersive) {
      controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
      controller.show(WindowInsetsCompat.Type.systemBars())
    }
  }

  private fun startLocalServer() {
    if (pairingServer != null) return
    val server = TvPairingServer(
      tvName = tvName,
      onSessionEnded = { cacheManager.purgeAll() },
    )
    val port = server.start()
    pairingServer = server
    serverState.value = server.state.value

    val ip = LocalNetworkValidator.findLocalIpv4Address()
    localHostState.value = ip
    localPortState.intValue = port
    tvCertFingerprintState.value = server.identity.fingerprintHex
    localAddressLabel.value = if (ip != null) "$ip:$port" else null

    val serviceName = "${PhotoCastConstants.NSD_SERVICE_NAME_PREFIX} - $tvName"
    nsdAdvertiser?.start(serviceName, port)
  }

  private fun stopLocalServer() {
    nsdAdvertiser?.stop()
    pairingServer?.stop()
    pairingServer = null
    serverState.value = TvPairingState.Waiting
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvPairingScreen(
  tvName: String,
  addressLabel: String?,
  localHost: String?,
  localPort: Int,
  tvCertFingerprint: String,
  pairingState: TvPairingState,
  mediaClient: TvMediaClient?,
  logEntries: List<LogEntry>,
  showJournal: Boolean,
  showUpdates: Boolean,
  onOpenJournal: () -> Unit,
  onCloseJournal: () -> Unit,
  onOpenUpdates: () -> Unit,
  onCloseUpdates: () -> Unit,
  onClearLogs: () -> Unit,
  onFullscreenChanged: (Boolean) -> Unit,
  onDisconnect: () -> Unit,
) {
  val bgBrush = Brush.horizontalGradient(
    colors = listOf(
      MaterialTheme.colorScheme.background,
      MaterialTheme.colorScheme.surface,
      MaterialTheme.colorScheme.background,
    )
  )

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(bgBrush),
    contentAlignment = Alignment.Center,
  ) {
    if (showJournal) {
      TvJournalScreen(
        entries = logEntries,
        onClear = onClearLogs,
        onBack = onCloseJournal,
      )
    } else if (showUpdates) {
      TvUpdateScreen(
        onBack = onCloseUpdates,
      )
    } else {
      when (pairingState) {
        is TvPairingState.Waiting -> Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 56.dp, vertical = 40.dp),
          contentAlignment = Alignment.Center,
        ) {
          TvWaitingContent(
            tvName = tvName,
            addressLabel = addressLabel,
            localHost = localHost,
            localPort = localPort,
            tvCertFingerprint = tvCertFingerprint,
            onOpenJournal = onOpenJournal,
            onOpenUpdates = onOpenUpdates,
          )
        }
        is TvPairingState.ShowingCode -> TvCodeContent(
          tvName = tvName,
          localHost = localHost,
          localPort = localPort,
          tvCertFingerprint = tvCertFingerprint,
          state = pairingState,
        )
        is TvPairingState.LockedOut -> TvLockedContent(state = pairingState)
        is TvPairingState.Connected -> {
          if (mediaClient != null) {
            TvConnectedMediaScreen(
              phoneName = pairingState.phoneName,
              mediaClient = mediaClient,
              onOpenJournal = onOpenJournal,
              onOpenUpdates = onOpenUpdates,
              onFullscreenChanged = onFullscreenChanged,
              onDisconnect = onDisconnect,
            )
          } else {
            TvConnectedWaitingMediaContent(
              state = pairingState,
              onOpenJournal = onOpenJournal,
              onDisconnect = onDisconnect,
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvWaitingContent(
  tvName: String,
  addressLabel: String?,
  localHost: String?,
  localPort: Int,
  tvCertFingerprint: String,
  onOpenJournal: () -> Unit,
  onOpenUpdates: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(48.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(
      modifier = Modifier.weight(1.1f),
      verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Image(
          painter = painterResource(id = R.drawable.icon),
          contentDescription = stringResource(id = R.string.cd_tv_icon),
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .size(64.dp)
            .clip(RoundedCornerShape(16.dp)),
        )
        Column {
          Text(
            text = tvName,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text = stringResource(id = R.string.tv_waiting_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      Text(
        text = stringResource(id = R.string.tv_waiting_hint),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Surface(
        colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp),
        border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Wifi,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(22.dp),
          )
          Text(
            text = if (addressLabel != null) {
              stringResource(id = R.string.tv_ip_label, addressLabel)
            } else {
              stringResource(id = R.string.tv_ip_unavailable)
            },
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
          onClick = onOpenJournal,
          colors = ButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          modifier = Modifier.testTag("tv_waiting_journal_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = stringResource(id = R.string.tv_action_journal),
            style = MaterialTheme.typography.labelLarge,
          )
        }

        Button(
          onClick = onOpenUpdates,
          colors = ButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          modifier = Modifier.testTag("tv_waiting_updates_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.SystemUpdate,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = stringResource(id = R.string.tv_action_updates),
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }
    }

    val connectQrPayload = remember(localHost, localPort, tvName, tvCertFingerprint) {
      if (!localHost.isNullOrBlank() && localPort > 0) {
        PairingQrPayload.Connect(
          host = localHost,
          port = localPort,
          tvName = tvName,
          tvCertFingerprint = tvCertFingerprint,
        ).encode()
      } else {
        null
      }
    }

    if (connectQrPayload != null) {
      TvQrCodeCard(
        payload = connectQrPayload,
        caption = stringResource(id = R.string.tv_waiting_qr_caption),
        contentDescription = stringResource(id = R.string.cd_tv_connect_qr),
        qrSize = 216.dp,
        testTag = "tv_waiting_qr_card",
      )
    } else {
      Image(
        painter = painterResource(id = R.drawable.banner),
        contentDescription = stringResource(id = R.string.cd_tv_banner),
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .weight(0.9f)
          .aspectRatio(16f / 9f)
          .clip(RoundedCornerShape(20.dp)),
      )
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvCodeContent(
  tvName: String,
  localHost: String?,
  localPort: Int,
  tvCertFingerprint: String,
  state: TvPairingState.ShowingCode,
) {
  var remainingSeconds by remember(state.expiresAtMillis) {
    mutableLongStateOf(
      ((state.expiresAtMillis - System.currentTimeMillis() + 999L) / 1000L).coerceAtLeast(0L)
    )
  }

  LaunchedEffect(state.expiresAtMillis) {
    while (remainingSeconds > 0L) {
      delay(250L)
      remainingSeconds = ((state.expiresAtMillis - System.currentTimeMillis() + 999L) / 1000L)
        .coerceAtLeast(0L)
    }
  }

  val formattedCode = if (state.code.length == 6) {
    "${state.code.substring(0, 3)}  ${state.code.substring(3, 6)}"
  } else {
    state.code
  }

  val pairQrPayload = remember(localHost, localPort, tvName, state.pairingId, state.code, tvCertFingerprint) {
    if (!localHost.isNullOrBlank() && localPort > 0 && state.pairingId.isNotBlank() && state.code.length == 6) {
      PairingQrPayload.Pair(
        host = localHost,
        port = localPort,
        tvName = tvName,
        pairingId = state.pairingId,
        code = state.code,
        tvCertFingerprint = tvCertFingerprint,
      ).encode()
    } else {
      null
    }
  }

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(20.dp),
    modifier = Modifier.padding(horizontal = 40.dp),
  ) {
    Text(
      text = stringResource(id = R.string.tv_code_title),
      style = MaterialTheme.typography.headlineSmall,
      color = MaterialTheme.colorScheme.primary,
    )
    Text(
      text = stringResource(id = R.string.tv_code_subtitle, state.phoneName),
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(32.dp),
    ) {
      Surface(
        colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(28.dp),
        border = Border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary)),
        modifier = Modifier.testTag("tv_code_card"),
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.padding(horizontal = 44.dp, vertical = 32.dp),
        ) {
          Text(
            text = formattedCode,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 68.sp,
            letterSpacing = 6.sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
          )
          Text(
            text = stringResource(id = R.string.tv_code_side_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (pairQrPayload != null) {
        TvQrCodeCard(
          payload = pairQrPayload,
          caption = stringResource(id = R.string.tv_code_qr_caption),
          contentDescription = stringResource(id = R.string.cd_tv_pair_qr),
          qrSize = 188.dp,
          testTag = "tv_pair_qr_card",
        )
      }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
      Text(
        text = stringResource(id = R.string.tv_code_remaining, remainingSeconds),
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.secondary,
      )
      Text(
        text = stringResource(id = R.string.tv_code_attempts, state.attemptsRemaining),
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLockedContent(state: TvPairingState.LockedOut) {
  var remainingSeconds by remember(state.lockedUntilMillis) {
    mutableLongStateOf(
      ((state.lockedUntilMillis - System.currentTimeMillis() + 999L) / 1000L).coerceAtLeast(0L)
    )
  }

  LaunchedEffect(state.lockedUntilMillis) {
    while (remainingSeconds > 0L) {
      delay(250L)
      remainingSeconds = ((state.lockedUntilMillis - System.currentTimeMillis() + 999L) / 1000L)
        .coerceAtLeast(0L)
    }
  }

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Icon(
      imageVector = Icons.Rounded.LockClock,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.primary,
      modifier = Modifier.size(64.dp),
    )
    Text(
      text = stringResource(id = R.string.tv_locked_title),
      style = MaterialTheme.typography.displaySmall,
      color = MaterialTheme.colorScheme.onBackground,
    )
    Text(
      text = stringResource(id = R.string.tv_locked_hint, remainingSeconds),
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvConnectedWaitingMediaContent(
  state: TvPairingState.Connected,
  onOpenJournal: () -> Unit,
  onDisconnect: () -> Unit,
) {
  val disconnectFocus = remember { FocusRequester() }
  var timedOut by remember(state.sessionToken) { mutableStateOf(false) }

  LaunchedEffect(state.sessionToken) {
    disconnectFocus.requestFocus()
    delay(10_000L)
    timedOut = true
    PhotoCastLog.warn("TV", "Aucun signal MEDIA_READY reçu après 10 s de connexion.")
  }

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(18.dp),
    modifier = Modifier.padding(horizontal = 48.dp),
  ) {
    Icon(
      imageVector = if (timedOut) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
      contentDescription = null,
      tint = if (timedOut) MaterialTheme.colorScheme.tertiary else TvEmerald,
      modifier = Modifier.size(72.dp),
    )
    Text(
      text = stringResource(id = R.string.tv_connected_title),
      style = MaterialTheme.typography.displaySmall,
      color = TvEmerald,
    )
    Text(
      text = stringResource(id = R.string.tv_connected_device, state.phoneName),
      style = MaterialTheme.typography.headlineSmall,
      color = MaterialTheme.colorScheme.onBackground,
    )
    Text(
      text = stringResource(
        id = if (timedOut) R.string.tv_connected_waiting_timeout else R.string.tv_connected_waiting_media,
      ),
      style = MaterialTheme.typography.bodyLarge,
      color = if (timedOut) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
      Button(
        onClick = onOpenJournal,
        colors = ButtonDefaults.colors(
          containerColor = MaterialTheme.colorScheme.surfaceVariant,
          contentColor = MaterialTheme.colorScheme.onBackground,
          focusedContainerColor = MaterialTheme.colorScheme.primary,
          focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier.testTag("tv_waiting_media_journal_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
          contentDescription = null,
          modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(id = R.string.tv_action_journal),
          style = MaterialTheme.typography.labelLarge,
        )
      }
      Button(
        onClick = onDisconnect,
        colors = ButtonDefaults.colors(
          containerColor = MaterialTheme.colorScheme.surfaceVariant,
          contentColor = MaterialTheme.colorScheme.onBackground,
          focusedContainerColor = MaterialTheme.colorScheme.primary,
          focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier
          .focusRequester(disconnectFocus)
          .testTag("tv_disconnect_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.LinkOff,
          contentDescription = null,
          modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(id = R.string.tv_action_disconnect),
          style = MaterialTheme.typography.labelLarge,
        )
      }
    }
  }
}
