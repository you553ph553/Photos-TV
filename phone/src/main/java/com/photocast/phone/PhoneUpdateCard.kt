package com.photocast.phone

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.photocast.phone.ui.theme.EmeraldStatus
import com.photocast.shared.update.GitHubReleaseInfo
import com.photocast.shared.update.GitHubReleaseUpdater
import com.photocast.shared.update.UpdateCheckResult
import kotlinx.coroutines.launch

/**
 * Carte de vérification des mises à jour depuis la dernière release GitHub.
 * Conforme au programme Google Play Creator : aucune installation directe d'APK
 * dans l'application — ouvre la release ou le lien APK via le navigateur système.
 */
@Composable
fun PhoneUpdateCard(
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val store = remember(context) { PhoneUpdateStore(context) }

  var repoInput by rememberSaveable { mutableStateOf(store.getRepoSlug()) }
  var includePrereleases by rememberSaveable { mutableStateOf(store.isIncludePrereleases()) }
  var isChecking by remember { mutableStateOf(false) }
  var result by remember { mutableStateOf<UpdateCheckResult?>(null) }
  var browserError by remember { mutableStateOf<String?>(null) }

  val currentVersion = BuildConfig.VERSION_NAME
  val versionLabel = if (BuildConfig.BUILD_RUN_NUMBER > 0) {
    "$currentVersion (build ${BuildConfig.BUILD_RUN_NUMBER})"
  } else {
    currentVersion
  }

  val runCheck: () -> Unit = {
    if (!isChecking) {
      browserError = null
      val savedSlug = store.setRepoSlug(repoInput)
      if (savedSlug == null) {
        result = UpdateCheckResult.Error(context.getString(R.string.update_invalid_repo))
      } else if (savedSlug.isEmpty()) {
        result = UpdateCheckResult.Error(context.getString(R.string.update_repo_missing))
      } else {
        repoInput = savedSlug
        isChecking = true
        result = null
        scope.launch {
          val check = GitHubReleaseUpdater.checkLatestRelease(
            rawRepoSlug = savedSlug,
            currentVersion = BuildConfig.VERSION_NAME,
            targetApkKeyword = "phone",
            includePrereleases = includePrereleases,
            currentRunNumber = BuildConfig.BUILD_RUN_NUMBER,
          )
          result = check
          isChecking = false
        }
      }
    }
  }

  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.SystemUpdate,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(id = R.string.update_section_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(id = R.string.update_current_version, versionLabel),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      OutlinedTextField(
        value = repoInput,
        onValueChange = {
          repoInput = it
          browserError = null
        },
        label = { Text(stringResource(id = R.string.update_repo_label)) },
        placeholder = { Text(stringResource(id = R.string.update_repo_placeholder)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
          keyboardType = KeyboardType.Uri,
          imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { runCheck() }),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("update_repo_input"),
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = stringResource(id = R.string.update_include_prereleases),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
        Switch(
          checked = includePrereleases,
          onCheckedChange = {
            includePrereleases = it
            store.setIncludePrereleases(it)
          },
          modifier = Modifier.testTag("update_prerelease_switch"),
        )
      }

      Button(
        onClick = runCheck,
        enabled = !isChecking,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("update_check_button"),
      ) {
        if (isChecking) {
          CircularProgressIndicator(
            color = MaterialTheme.colorScheme.onPrimary,
            strokeWidth = 2.dp,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = stringResource(id = R.string.update_checking),
            style = MaterialTheme.typography.labelLarge,
          )
        } else {
          Icon(
            imageVector = Icons.Rounded.SystemUpdate,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = stringResource(id = R.string.update_check_action),
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }

      when (val state = result) {
        is UpdateCheckResult.UpToDate -> {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = EmeraldStatus,
              modifier = Modifier.size(20.dp),
            )
            Text(
              text = stringResource(id = R.string.update_up_to_date, state.latestRelease.tagName),
              style = MaterialTheme.typography.bodyMedium,
              color = EmeraldStatus,
            )
          }
          OutlinedButton(
            onClick = {
              openReleaseUrl(context, state.latestRelease.htmlUrl) { msg -> browserError = msg }
            },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("update_open_release_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = stringResource(id = R.string.update_open_release),
              style = MaterialTheme.typography.labelLarge,
            )
          }
        }

        is UpdateCheckResult.UpdateAvailable -> {
          PhoneReleaseDetailsBox(
            release = state.release,
            onOpenUrl = { url ->
              openReleaseUrl(context, url) { msg -> browserError = msg }
            },
          )
        }

        is UpdateCheckResult.NoReleaseFound -> {
          Text(
            text = stringResource(id = R.string.update_no_release, state.repoSlug),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        is UpdateCheckResult.Error -> {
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
              text = state.message,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
        }

        null -> Unit
      }

      if (browserError != null) {
        Text(
          text = browserError.orEmpty(),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.tertiary,
        )
      }

      Text(
        text = stringResource(id = R.string.update_browser_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun PhoneReleaseDetailsBox(
  release: GitHubReleaseInfo,
  onOpenUrl: (String) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val label = if (release.isPrerelease) {
      stringResource(id = R.string.update_available_prerelease, release.tagName)
    } else {
      stringResource(id = R.string.update_available_title, release.tagName)
    }
    Text(
      text = label,
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.primary,
    )
    if (release.title.isNotBlank() && release.title != release.tagName) {
      Text(
        text = release.title,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
    val dateLabel = release.publishedAt.take(10)
    if (dateLabel.isNotBlank()) {
      Text(
        text = stringResource(id = R.string.update_published_date, dateLabel),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (release.body.isNotBlank()) {
      Text(
        text = release.body.take(400),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 6,
        overflow = TextOverflow.Ellipsis,
      )
    }

    val apk = release.matchingApk
    if (apk != null) {
      val sizeStr = GitHubReleaseUpdater.formatFileSize(apk.sizeBytes)
      Text(
        text = if (sizeStr.isNotEmpty()) "${apk.name} ($sizeStr)" else apk.name,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.secondary,
      )
      Button(
        onClick = { onOpenUrl(apk.downloadUrl) },
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("update_download_apk_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Download,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(id = R.string.update_download_in_browser),
          style = MaterialTheme.typography.labelLarge,
        )
      }
    }

    OutlinedButton(
      onClick = { onOpenUrl(release.htmlUrl) },
      shape = RoundedCornerShape(10.dp),
      modifier = Modifier
        .fillMaxWidth()
        .height(48.dp)
        .testTag("update_open_release_button"),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = stringResource(id = R.string.update_open_release),
        style = MaterialTheme.typography.labelLarge,
      )
    }
  }
}

private fun openReleaseUrl(
  context: Context,
  url: String,
  onError: (String) -> Unit,
) {
  if (!GitHubReleaseUpdater.isSafeGitHubUrl(url)) {
    onError(context.getString(R.string.update_unsafe_url))
    return
  }
  val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  }
  runCatching { context.startActivity(intent) }
    .onFailure { onError(context.getString(R.string.update_no_browser)) }
}
