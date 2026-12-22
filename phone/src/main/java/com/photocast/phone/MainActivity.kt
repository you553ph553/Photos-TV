package com.photocast.phone

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photocast.phone.net.DiscoveredTv
import com.photocast.phone.service.PhotoCastServerService
import com.photocast.phone.ui.theme.EmeraldStatus
import com.photocast.phone.ui.theme.PhotoCastPhoneTheme
import com.photocast.shared.diag.LogEntry
import com.photocast.shared.media.AlbumInfo
import com.photocast.shared.media.MusicTrackInfo
import com.photocast.shared.media.RemoteCommand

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
        val logEntries by viewModel.logEntries.collectAsStateWithLifecycle()
        var showJournal by rememberSaveable { mutableStateOf(false) }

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
            logEntries = logEntries,
            showJournal = showJournal,
            onToggleJournal = { showJournal = !showJournal },
            onClearLogs = viewModel::clearLogs,
            onStartSearch = viewModel::startSearch,
            onStopSearch = viewModel::stopSearch,
            onSelectTv = viewModel::connectToTv,
            onConnectManualIp = viewModel::connectManualIp,
            onClearManualError = viewModel::clearManualError,
            onSubmitCode = viewModel::submitCode,
            onRequestNewCode = viewModel::requestNewCode,
            onCancelPairing = viewModel::cancelPairing,
            onRefreshAlbums = viewModel::refreshAlbums,
            onToggleAlbum = viewModel::toggleAlbum,
            onSelectMusic = viewModel::selectMusicTrack,
            onClearMusic = viewModel::clearMusicTrack,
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
  logEntries: List<LogEntry>,
  showJournal: Boolean,
  onToggleJournal: () -> Unit,
  onClearLogs: () -> Unit,
  onStartSearch: () -> Unit,
  onStopSearch: () -> Unit,
  onSelectTv: (DiscoveredTv) -> Unit,
  onConnectManualIp: (String) -> Unit,
  onClearManualError: () -> Unit,
  onSubmitCode: (String) -> Unit,
  onRequestNewCode: () -> Unit,
  onCancelPairing: () -> Unit,
  onRefreshAlbums: () -> Unit,
  onToggleAlbum: (String) -> Unit,
  onSelectMusic: (Uri) -> Unit,
  onClearMusic: () -> Unit,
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
              onRequestNewCode = onRequestNewCode,
              onCancel = onCancelPairing,
            )
          }
          is PhoneConnectionState.Connected -> {
            ConnectedContent(
              tvName = uiState.session.tvName,
              albums = albums,
              selectedAlbumIds = selectedAlbumIds,
              isPlayingRemote = isPlayingRemote,
              mediaServerStatus = mediaServerStatus,
              musicTrack = musicTrack,
              onRefreshAlbums = onRefreshAlbums,
              onToggleAlbum = onToggleAlbum,
              onSelectMusic = onSelectMusic,
              onClearMusic = onClearMusic,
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
        imageVector = Icons.Rounded.ReceiptLong,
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
}

@Composable
private fun CodeEntryContent(
  state: PhoneConnectionState.EnterCode,
  onSubmitCode: (String) -> Unit,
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

@Composable
private fun ConnectedContent(
  tvName: String,
  albums: List<AlbumInfo>,
  selectedAlbumIds: Set<String>,
  isPlayingRemote: Boolean,
  mediaServerStatus: MediaServerStatus,
  musicTrack: MusicTrackInfo,
  onRefreshAlbums: () -> Unit,
  onToggleAlbum: (String) -> Unit,
  onSelectMusic: (Uri) -> Unit,
  onClearMusic: () -> Unit,
  onRetryMediaHandshake: () -> Unit,
  onSendCommand: (RemoteCommand) -> Unit,
  onDisconnect: () -> Unit,
) {
  val context = LocalContext.current
  val musicPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      onSelectMusic(uri)
    }
  }
  val mediaPermissions = remember {
    when {
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        Manifest.permission.POST_NOTIFICATIONS,
      )
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.POST_NOTIFICATIONS,
      )
      else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
  }

  var permVersion by remember { mutableStateOf(0) }
  var autoPrompted by rememberSaveable(tvName) { mutableStateOf(false) }

  val hasFullAccess = remember(permVersion) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED
    }
  }
  val hasPartialAccess = remember(permVersion) {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
      !hasFullAccess &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
      PackageManager.PERMISSION_GRANTED
  }

  val launcher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions(),
  ) {
    permVersion += 1
    onRefreshAlbums()
  }

  // Demande automatiquement les permissions médias dès la connexion établie.
  LaunchedEffect(hasFullAccess, hasPartialAccess) {
    if (hasFullAccess || hasPartialAccess) {
      onRefreshAlbums()
    } else if (!autoPrompted) {
      autoPrompted = true
      launcher.launch(mediaPermissions)
    }
  }

  // En-tête connecté compact + état du serveur local HTTPS
  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, EmeraldStatus.copy(alpha = 0.5f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.CheckCircle,
          contentDescription = null,
          tint = EmeraldStatus,
          modifier = Modifier.size(32.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(id = R.string.state_connected_title),
            style = MaterialTheme.typography.titleMedium,
            color = EmeraldStatus,
          )
          Text(
            text = stringResource(id = R.string.state_connected_subtitle, tvName),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        OutlinedButton(
          onClick = onDisconnect,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier
            .height(48.dp)
            .testTag("disconnect_button"),
        ) {
          Icon(imageVector = Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(text = stringResource(id = R.string.action_disconnect), style = MaterialTheme.typography.labelLarge)
        }
      }

      when (mediaServerStatus) {
        is MediaServerStatus.Idle -> Unit
        is MediaServerStatus.Starting -> {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            CircularProgressIndicator(
              strokeWidth = 2.dp,
              modifier = Modifier.size(16.dp),
              color = MaterialTheme.colorScheme.secondary,
            )
            Text(
              text = stringResource(id = R.string.server_status_starting),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.secondary,
            )
          }
        }
        is MediaServerStatus.Running -> {
          Text(
            text = stringResource(id = R.string.server_status_running, mediaServerStatus.port),
            style = MaterialTheme.typography.bodyMedium,
            color = EmeraldStatus,
          )
        }
        is MediaServerStatus.Error -> {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = stringResource(id = R.string.server_status_error, mediaServerStatus.message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary,
              )
            }
            OutlinedButton(
              onClick = onRetryMediaHandshake,
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("retry_media_server_button"),
            ) {
              Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(id = R.string.action_retry), style = MaterialTheme.typography.labelLarge)
            }
          }
        }
      }
    }
  }

  // Télécommande WebSocket TLS temps réel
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
        text = stringResource(id = R.string.section_remote),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(
          onClick = { onSendCommand(RemoteCommand.PREV) },
          modifier = Modifier.testTag("remote_prev_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.SkipPrevious,
            contentDescription = stringResource(id = R.string.action_prev),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(28.dp),
          )
        }
        Button(
          onClick = {
            onSendCommand(if (isPlayingRemote) RemoteCommand.PAUSE else RemoteCommand.PLAY)
          },
          shape = CircleShape,
          modifier = Modifier
            .height(52.dp)
            .testTag("remote_play_pause_button"),
        ) {
          Icon(
            imageVector = if (isPlayingRemote) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = stringResource(id = R.string.action_play_pause),
            modifier = Modifier.size(26.dp),
          )
        }
        IconButton(
          onClick = { onSendCommand(RemoteCommand.NEXT) },
          modifier = Modifier.testTag("remote_next_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = stringResource(id = R.string.action_next),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(28.dp),
          )
        }
      }
      OutlinedButton(
        onClick = { onSendCommand(RemoteCommand.TOGGLE_METRICS) },
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("remote_toggle_metrics_button"),
      ) {
        Icon(imageVector = Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(id = R.string.action_toggle_metrics), style = MaterialTheme.typography.labelLarge)
      }
    }
  }

  // Musique locale pour le diaporama TV (sélecteur système sans permission de stockage)
  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.MusicNote,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(20.dp),
        )
        Text(
          text = stringResource(id = R.string.section_music),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }

      if (musicTrack.available) {
        Text(
          text = musicTrack.displayName,
          style = MaterialTheme.typography.bodyLarge,
          color = EmeraldStatus,
        )
        Text(
          text = stringResource(id = R.string.music_selected_hint),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = { musicPickerLauncher.launch(arrayOf("audio/*")) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("change_music_button"),
          ) {
            Text(text = stringResource(id = R.string.action_change_music), style = MaterialTheme.typography.labelLarge)
          }
          OutlinedButton(
            onClick = onClearMusic,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
              .height(48.dp)
              .testTag("remove_music_button"),
          ) {
            Icon(imageVector = Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(id = R.string.action_remove_music), style = MaterialTheme.typography.labelLarge)
          }
        }
      } else {
        Text(
          text = stringResource(id = R.string.music_none_selected),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
          onClick = { musicPickerLauncher.launch(arrayOf("audio/*")) },
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("pick_music_button"),
        ) {
          Icon(imageVector = Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text(text = stringResource(id = R.string.action_pick_music), style = MaterialTheme.typography.labelLarge)
        }
      }
    }
  }

  // Choix des albums partagés (MediaStore + accès partiel Android 14+)
  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.PhotoLibrary,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = stringResource(id = R.string.section_shared_albums),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        if (hasFullAccess || hasPartialAccess) {
          IconButton(onClick = onRefreshAlbums) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      if (!hasFullAccess && !hasPartialAccess) {
        Text(
          text = stringResource(id = R.string.media_permission_denied_hint),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.tertiary,
        )
        Button(
          onClick = { launcher.launch(mediaPermissions) },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("grant_media_button"),
        ) {
          Text(text = stringResource(id = R.string.action_grant_media), style = MaterialTheme.typography.labelLarge)
        }
      } else {
        if (hasPartialAccess) {
          Text(
            text = stringResource(id = R.string.media_partial_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary,
          )
          OutlinedButton(
            onClick = { launcher.launch(mediaPermissions) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
          ) {
            Text(text = stringResource(id = R.string.action_add_more_media), style = MaterialTheme.typography.labelLarge)
          }
        }

        if (albums.isEmpty()) {
          Text(
            text = stringResource(id = R.string.albums_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          if (selectedAlbumIds.isEmpty()) {
            Text(
              text = stringResource(id = R.string.albums_select_prompt),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.secondary,
            )
          }
          albums.forEach { album ->
            val checked = selectedAlbumIds.contains(album.id)
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { onToggleAlbum(album.id) }
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .testTag("album_row_${album.id}"),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Checkbox(
                checked = checked,
                onCheckedChange = { onToggleAlbum(album.id) },
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = album.name,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = stringResource(id = R.string.album_item_count, album.count),
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    }
  }
}
