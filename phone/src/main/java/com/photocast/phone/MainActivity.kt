package com.photocast.phone

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photocast.phone.net.DiscoveredTv
import com.photocast.phone.service.PhotoCastServerService
import com.photocast.phone.ui.theme.PhotoCastPhoneTheme
import com.photocast.shared.diag.LogEntry
import com.photocast.shared.media.AlbumInfo
import com.photocast.shared.media.MusicTrackInfo
import com.photocast.shared.media.PlaybackStatusReport
import com.photocast.shared.media.RemoteCommand
import com.photocast.shared.media.SlideshowTransition

class MainActivity : ComponentActivity() {

  private val viewModel: PhonePairingViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      PhotoCastPhoneTheme {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val discoveredTvs by viewModel.discoveredTvs.collectAsStateWithLifecycle()
        val manualError by viewModel.manualError.collectAsStateWithLifecycle()
        val albums by viewModel.albums.collectAsStateWithLifecycle()
        val selectedAlbumIds by viewModel.selectedAlbumIds.collectAsStateWithLifecycle()
        val isPlayingRemote by viewModel.isPlayingRemote.collectAsStateWithLifecycle()
        val mediaServerStatus by viewModel.mediaServerStatus.collectAsStateWithLifecycle()
        val musicTrack by viewModel.musicTrack.collectAsStateWithLifecycle()
        val playbackStatus by viewModel.playbackStatus.collectAsStateWithLifecycle()
        val slideshowSpeedSeconds by viewModel.slideshowSpeedSeconds.collectAsStateWithLifecycle()
        val slideshowTransition by viewModel.slideshowTransition.collectAsStateWithLifecycle()
        val musicVolume by viewModel.musicVolume.collectAsStateWithLifecycle()
        val musicEnabled by viewModel.musicEnabled.collectAsStateWithLifecycle()
        val logEntries by viewModel.logEntries.collectAsStateWithLifecycle()
        var showJournal by rememberSaveable { mutableStateOf(false) }
        var showQrScanner by rememberSaveable { mutableStateOf(false) }

        Scaffold(
          modifier = Modifier.fillMaxSize(),
          containerColor = MaterialTheme.colorScheme.background,
          contentWindowInsets = WindowInsets.safeDrawing,
        ) { innerPadding ->
          PhonePairingScreen(
            uiState = uiState,
            discoveredTvs = discoveredTvs,
            manualError = manualError,
            albums = albums,
            selectedAlbumIds = selectedAlbumIds,
            isPlayingRemote = isPlayingRemote,
            mediaServerStatus = mediaServerStatus,
            musicTrack = musicTrack,
            playbackStatus = playbackStatus,
            slideshowSpeedSeconds = slideshowSpeedSeconds,
            slideshowTransition = slideshowTransition,
            musicVolume = musicVolume,
            musicEnabled = musicEnabled,
            logEntries = logEntries,
            showJournal = showJournal,
            showQrScanner = showQrScanner,
            onToggleJournal = {
              showQrScanner = false
              showJournal = !showJournal
            },
            onOpenJournal = {
              showQrScanner = false
              showJournal = true
            },
            onOpenQrScanner = {
              showJournal = false
              showQrScanner = true
            },
            onCloseQrScanner = { showQrScanner = false },
            onQrScanned = { raw ->
              val err = viewModel.handleScannedQr(raw)
              if (err == null) {
                showQrScanner = false
              }
              err
            },
            onClearLogs = viewModel::clearLogs,
            onStartSearch = viewModel::startSearch,
            onStopSearch = viewModel::stopSearch,
            onSelectTv = viewModel::connectToTv,
            onConnectManualIp = viewModel::connectManualIp,
            onClearManualError = viewModel::clearManualError,
            onSubmitCode = { code -> viewModel.submitCode(code) },
            onRequestNewCode = viewModel::requestNewCode,
            onCancelPairing = viewModel::cancelPairing,
            loadAlbumPreview = viewModel::loadAlbumPreview,
            loadItemPreview = viewModel::loadItemPreview,
            onRefreshAlbums = viewModel::refreshAlbums,
            onToggleAlbum = viewModel::toggleAlbum,
            onSelectMusic = viewModel::selectMusicTrack,
            onClearMusic = viewModel::clearMusicTrack,
            onSetSpeed = viewModel::setSlideshowSpeed,
            onSetTransition = viewModel::setSlideshowTransition,
            onSetMusicVolume = viewModel::setMusicVolume,
            onSetMusicEnabled = viewModel::setMusicEnabled,
            onRetryMediaHandshake = viewModel::retryMediaHandshake,
            onSendCommand = viewModel::sendRemoteCommand,
            onDisconnect = viewModel::disconnect,
            modifier = Modifier
              .fillMaxSize()
              .padding(innerPadding),
          )
        }
      }
    }
  }

  override fun onDestroy() {
    if (isFinishing && !PhotoCastServerService.isRunning.value) {
      (application as PhotoCastPhoneApp).cacheManager.purgeAll()
    }
    super.onDestroy()
  }
}

@Composable
private fun PhonePairingScreen(
  uiState: PhoneConnectionState,
  discoveredTvs: List<DiscoveredTv>,
  manualError: String?,
  albums: List<AlbumInfo>,
  selectedAlbumIds: Set<String>,
  isPlayingRemote: Boolean,
  mediaServerStatus: MediaServerStatus,
  musicTrack: MusicTrackInfo,
  playbackStatus: PlaybackStatusReport,
  slideshowSpeedSeconds: Int,
  slideshowTransition: SlideshowTransition,
  musicVolume: Float,
  musicEnabled: Boolean,
  logEntries: List<LogEntry>,
  showJournal: Boolean,
  showQrScanner: Boolean,
  onToggleJournal: () -> Unit,
  onOpenJournal: () -> Unit,
  onOpenQrScanner: () -> Unit,
  onCloseQrScanner: () -> Unit,
  onQrScanned: (String) -> String?,
  onClearLogs: () -> Unit,
  onStartSearch: () -> Unit,
  onStopSearch: () -> Unit,
  onSelectTv: (DiscoveredTv) -> Unit,
  onConnectManualIp: (String) -> Unit,
  onClearManualError: () -> Unit,
  onSubmitCode: (String) -> Unit,
  onRequestNewCode: () -> Unit,
  onCancelPairing: () -> Unit,
  loadAlbumPreview: (String) -> Bitmap?,
  loadItemPreview: (Long, Boolean) -> Bitmap?,
  onRefreshAlbums: () -> Unit,
  onToggleAlbum: (String) -> Unit,
  onSelectMusic: (Uri) -> Unit,
  onClearMusic: () -> Unit,
  onSetSpeed: (Int) -> Unit,
  onSetTransition: (SlideshowTransition) -> Unit,
  onSetMusicVolume: (Float) -> Unit,
  onSetMusicEnabled: (Boolean) -> Unit,
  onRetryMediaHandshake: () -> Unit,
  onSendCommand: (RemoteCommand) -> Unit,
  onDisconnect: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val bg = Brush.verticalGradient(
    colors = listOf(
      MaterialTheme.colorScheme.background,
      MaterialTheme.colorScheme.surface,
      MaterialTheme.colorScheme.background,
    )
  )

  Box(
    modifier = modifier.background(bg),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier = Modifier
        .widthIn(max = 560.dp)
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 24.dp),
      verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
      AppHeader(
        showJournal = showJournal,
        onToggleJournal = onToggleJournal,
      )

      if (showJournal) {
        PhoneJournalContent(
          entries = logEntries,
          onClear = onClearLogs,
          onBack = onToggleJournal,
        )
      } else if (showQrScanner && uiState !is PhoneConnectionState.Connected) {
        PhoneQrScannerScreen(
          onQrScanned = onQrScanned,
          onClose = onCloseQrScanner,
        )
      } else {
        when (uiState) {
          is PhoneConnectionState.Idle,
          is PhoneConnectionState.Searching,
          is PhoneConnectionState.NoTvFound,
          is PhoneConnectionState.RequestingCode,
          -> {
            DiscoveryHomeContent(
              uiState = uiState,
              discoveredTvs = discoveredTvs,
              manualError = manualError,
              onStartSearch = onStartSearch,
              onStopSearch = onStopSearch,
              onOpenQrScanner = onOpenQrScanner,
              onSelectTv = onSelectTv,
              onConnectManualIp = onConnectManualIp,
              onClearManualError = onClearManualError,
            )
          }
          is PhoneConnectionState.EnterCode -> {
            BackHandler { onCancelPairing() }
            CodeEntryContent(
              state = uiState,
              onSubmitCode = onSubmitCode,
              onOpenQrScanner = onOpenQrScanner,
              onRequestNewCode = onRequestNewCode,
              onCancel = onCancelPairing,
            )
          }
          is PhoneConnectionState.Connected -> {
            ConnectedDashboardContent(
              tvName = uiState.session.tvName,
              albums = albums,
              selectedAlbumIds = selectedAlbumIds,
              isPlayingRemote = isPlayingRemote,
              mediaServerStatus = mediaServerStatus,
              musicTrack = musicTrack,
              playbackStatus = playbackStatus,
              slideshowSpeedSeconds = slideshowSpeedSeconds,
              slideshowTransition = slideshowTransition,
              musicVolume = musicVolume,
              musicEnabled = musicEnabled,
              loadAlbumPreview = loadAlbumPreview,
              loadItemPreview = loadItemPreview,
              onRefreshAlbums = onRefreshAlbums,
              onToggleAlbum = onToggleAlbum,
              onSelectMusic = onSelectMusic,
              onClearMusic = onClearMusic,
              onSetSpeed = onSetSpeed,
              onSetTransition = onSetTransition,
              onSetMusicVolume = onSetMusicVolume,
              onSetMusicEnabled = onSetMusicEnabled,
              onOpenJournal = onOpenJournal,
              onRetryMediaHandshake = onRetryMediaHandshake,
              onSendCommand = onSendCommand,
              onDisconnect = onDisconnect,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun AppHeader(
  showJournal: Boolean,
  onToggleJournal: () -> Unit,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Image(
      painter = painterResource(id = R.drawable.icon),
      contentDescription = stringResource(id = R.string.cd_phone_icon),
      contentScale = ContentScale.Crop,
      modifier = Modifier
        .size(52.dp)
        .clip(RoundedCornerShape(14.dp)),
    )
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = stringResource(id = R.string.app_name),
        style = MaterialTheme.typography.displaySmall,
        color = MaterialTheme.colorScheme.onBackground,
      )
      Text(
        text = stringResource(id = R.string.phone_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    OutlinedButton(
      onClick = onToggleJournal,
      shape = RoundedCornerShape(10.dp),
      modifier = Modifier
        .height(48.dp)
        .testTag("header_journal_button"),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = stringResource(id = if (showJournal) R.string.action_back else R.string.action_journal),
        style = MaterialTheme.typography.labelLarge,
      )
    }
  }
}

@Composable
private fun DiscoveryHomeContent(
  uiState: PhoneConnectionState,
  discoveredTvs: List<DiscoveredTv>,
  manualError: String?,
  onStartSearch: () -> Unit,
  onStopSearch: () -> Unit,
  onOpenQrScanner: () -> Unit,
  onSelectTv: (DiscoveredTv) -> Unit,
  onConnectManualIp: (String) -> Unit,
  onClearManualError: () -> Unit,
) {
  var manualIp by rememberSaveable { mutableStateOf("") }
  val isSearching = uiState is PhoneConnectionState.Searching
  val isConnecting = uiState is PhoneConnectionState.RequestingCode

  Button(
    onClick = if (isSearching) onStopSearch else onStartSearch,
    enabled = !isConnecting,
    colors = ButtonDefaults.buttonColors(
      containerColor = MaterialTheme.colorScheme.primary,
      contentColor = MaterialTheme.colorScheme.onPrimary,
    ),
    shape = RoundedCornerShape(14.dp),
    modifier = Modifier
      .fillMaxWidth()
      .height(52.dp)
      .testTag("search_tv_button"),
  ) {
    if (isSearching || isConnecting) {
      CircularProgressIndicator(
        color = MaterialTheme.colorScheme.onPrimary,
        strokeWidth = 2.dp,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(10.dp))
      Text(
        text = stringResource(
          id = if (isConnecting) R.string.state_requesting_code else R.string.action_stop_search,
        ),
        style = MaterialTheme.typography.labelLarge,
      )
    } else {
      Icon(
        imageVector = Icons.Rounded.Search,
        contentDescription = null,
        modifier = Modifier.size(20.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = stringResource(id = R.string.action_search_tv),
        style = MaterialTheme.typography.labelLarge,
      )
    }
  }

  OutlinedButton(
    onClick = onOpenQrScanner,
    enabled = !isConnecting,
    shape = RoundedCornerShape(14.dp),
    modifier = Modifier
      .fillMaxWidth()
      .height(48.dp)
      .testTag("scan_qr_home_button"),
  ) {
    Icon(
      imageVector = Icons.Rounded.QrCodeScanner,
      contentDescription = null,
      modifier = Modifier.size(20.dp),
    )
    Spacer(modifier = Modifier.width(8.dp))
    Text(
      text = stringResource(id = R.string.action_scan_qr),
      style = MaterialTheme.typography.labelLarge,
    )
  }

  if (isSearching) {
    Text(
      text = stringResource(id = R.string.state_searching),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.secondary,
    )
  }

  if (uiState is PhoneConnectionState.NoTvFound && discoveredTvs.isEmpty()) {
    Card(
      shape = MaterialTheme.shapes.medium,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Tv,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(22.dp),
        )
        Text(
          text = stringResource(id = R.string.state_no_tv_found),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }

  if (discoveredTvs.isNotEmpty()) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(
        text = stringResource(id = R.string.section_discovered),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
      discoveredTvs.forEach { tv ->
        Card(
          onClick = { onSelectTv(tv) },
          enabled = !isConnecting,
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("tv_item_${tv.host}"),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Surface(
              color = MaterialTheme.colorScheme.secondaryContainer,
              shape = CircleShape,
              modifier = Modifier.size(44.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.Tv,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSecondaryContainer,
                  modifier = Modifier.size(22.dp),
                )
              }
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = tv.serviceName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "${tv.host}:${tv.port}",
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              text = stringResource(id = R.string.action_choose_tv),
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }
    }
  }

  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = stringResource(id = R.string.section_manual_ip),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      OutlinedTextField(
        value = manualIp,
        onValueChange = {
          manualIp = it
          if (manualError != null) onClearManualError()
        },
        label = { Text(stringResource(id = R.string.manual_ip_label)) },
        placeholder = { Text(stringResource(id = R.string.manual_ip_placeholder)) },
        singleLine = true,
        isError = manualError != null,
        keyboardOptions = KeyboardOptions(
          keyboardType = KeyboardType.Uri,
          imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onConnectManualIp(manualIp) }),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("manual_ip_input"),
      )
      if (manualError != null) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = manualError,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.tertiary,
          )
        }
      }
      OutlinedButton(
        onClick = { onConnectManualIp(manualIp) },
        enabled = !isConnecting && manualIp.isNotBlank(),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("manual_connect_button"),
      ) {
        Text(
          text = stringResource(id = R.string.action_connect_manual),
          style = MaterialTheme.typography.labelLarge,
        )
      }
    }
  }

  PhoneUpdateCard()
}

@Composable
private fun CodeEntryContent(
  state: PhoneConnectionState.EnterCode,
  onSubmitCode: (String) -> Unit,
  onOpenQrScanner: () -> Unit,
  onRequestNewCode: () -> Unit,
  onCancel: () -> Unit,
) {
  var code by rememberSaveable(state.challenge.pairingId) { mutableStateOf("") }

  Card(
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = CircleShape,
        modifier = Modifier.size(52.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.Key,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(26.dp),
          )
        }
      }

      Text(
        text = stringResource(id = R.string.code_screen_title, state.challenge.tvName),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
      )
      Text(
        text = stringResource(id = R.string.code_screen_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )

      OutlinedTextField(
        value = code,
        onValueChange = { input ->
          code = input.filter { it.isDigit() }.take(6)
        },
        label = { Text(stringResource(id = R.string.code_field_label)) },
        singleLine = true,
        enabled = !state.isExpired && !state.isVerifying,
        isError = state.errorMessage != null,
        textStyle = MaterialTheme.typography.displaySmall.copy(
          fontFamily = FontFamily.Monospace,
          letterSpacing = 6.sp,
          textAlign = TextAlign.Center,
        ),
        keyboardOptions = KeyboardOptions(
          keyboardType = KeyboardType.NumberPassword,
          imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(
          onDone = {
            if (code.length == 6 && !state.isExpired) onSubmitCode(code)
          },
        ),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("pairing_code_input"),
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = if (state.isExpired) {
            stringResource(id = R.string.state_code_expired)
          } else {
            stringResource(id = R.string.code_remaining_time, state.remainingSeconds)
          },
          style = MaterialTheme.typography.labelLarge,
          color = if (state.isExpired) {
            MaterialTheme.colorScheme.tertiary
          } else {
            MaterialTheme.colorScheme.secondary
          },
        )
        if (!state.isExpired) {
          Text(
            text = stringResource(id = R.string.code_attempts_left, state.attemptsRemaining),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (state.errorMessage != null && !state.isExpired) {
        Text(
          text = state.errorMessage,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.tertiary,
          textAlign = TextAlign.Center,
        )
      }

      if (state.isExpired) {
        Button(
          onClick = onRequestNewCode,
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("new_code_button"),
        ) {
          Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text(text = stringResource(id = R.string.action_new_code), style = MaterialTheme.typography.labelLarge)
        }
      } else {
        Button(
          onClick = { onSubmitCode(code) },
          enabled = code.length == 6 && !state.isVerifying,
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("verify_code_button"),
        ) {
          if (state.isVerifying) {
            CircularProgressIndicator(
              color = MaterialTheme.colorScheme.onPrimary,
              strokeWidth = 2.dp,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(id = R.string.state_verifying), style = MaterialTheme.typography.labelLarge)
          } else {
            Text(text = stringResource(id = R.string.action_verify_code), style = MaterialTheme.typography.labelLarge)
          }
        }
      }

      if (!state.isExpired && !state.isVerifying) {
        OutlinedButton(
          onClick = onOpenQrScanner,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("scan_qr_code_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.QrCodeScanner,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = stringResource(id = R.string.action_scan_qr_code_screen),
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }

      TextButton(
        onClick = onCancel,
        modifier = Modifier
          .height(48.dp)
          .testTag("cancel_pairing_button"),
      ) {
        Icon(imageVector = Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = stringResource(id = R.string.action_cancel), style = MaterialTheme.typography.labelLarge)
      }
    }
  }
}

