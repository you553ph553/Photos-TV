package com.photocast.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.photocast.shared.update.GitHubReleaseInfo
import com.photocast.shared.update.GitHubReleaseUpdater
import com.photocast.shared.update.UpdateCheckResult
import com.photocast.tv.ui.theme.TvEmerald
import com.photocast.tv.ui.theme.TvGlassSurface
import kotlinx.coroutines.launch

/**
 * Écran de vérification des mises à jour GitHub Releases adapté à la télécommande TV (D-pad).
 * Conforme au programme Google Play Creator : aucune installation directe d'APK
 * dans l'application — ouvre la release ou le lien APK via le navigateur système.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvUpdateScreen(
  onBack: () -> Unit,
) {
  BackHandler(onBack = onBack)

  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val store = remember(context) { TvUpdateStore(context) }
  val checkFocus = remember { FocusRequester() }

  var repoInput by remember { mutableStateOf(store.getRepoSlug()) }
  var includePrereleases by remember { mutableStateOf(store.isIncludePrereleases()) }
  var isChecking by remember { mutableStateOf(false) }
  var result by remember { mutableStateOf<UpdateCheckResult?>(null) }
  var browserFeedback by remember { mutableStateOf<String?>(null) }

  val currentVersion = BuildConfig.VERSION_NAME
  val versionLabel = if (BuildConfig.BUILD_RUN_NUMBER > 0) {
    "$currentVersion (build ${BuildConfig.BUILD_RUN_NUMBER})"
  } else {
    currentVersion
  }

  LaunchedEffect(Unit) {
    runCatching { checkFocus.requestFocus() }
  }

  val runCheck: () -> Unit = {
    if (!isChecking) {
      browserFeedback = null
      val savedSlug = store.setRepoSlug(repoInput)
      if (savedSlug == null) {
        result = UpdateCheckResult.Error(context.getString(R.string.tv_update_invalid_repo))
      } else if (savedSlug.isEmpty()) {
        result = UpdateCheckResult.Error(context.getString(R.string.tv_update_repo_missing))
      } else {
        repoInput = savedSlug
        isChecking = true
        result = null
        scope.launch {
          val check = GitHubReleaseUpdater.checkLatestRelease(
            rawRepoSlug = savedSlug,
            currentVersion = BuildConfig.VERSION_NAME,
            targetApkKeyword = "tv",
            includePrereleases = includePrereleases,
            currentRunNumber = BuildConfig.BUILD_RUN_NUMBER,
          )
          result = check
          isChecking = false
        }
      }
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 56.dp, vertical = 36.dp)
      .verticalScroll(rememberScrollState())
      .testTag("tv_update_screen"),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Button(
        onClick = onBack,
        colors = ButtonDefaults.colors(
          containerColor = TvGlassSurface,
          contentColor = MaterialTheme.colorScheme.onBackground,
          focusedContainerColor = MaterialTheme.colorScheme.primary,
          focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier.testTag("tv_update_back_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(id = R.string.tv_action_back),
          style = MaterialTheme.typography.labelLarge,
        )
      }

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = stringResource(id = R.string.tv_update_title),
          style = MaterialTheme.typography.displaySmall,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text = stringResource(id = R.string.tv_update_current_version, versionLabel),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Surface(
      colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
      shape = RoundedCornerShape(20.dp),
      border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f))),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Text(
          text = stringResource(id = R.string.tv_update_repo_label),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f))
            .border(
              width = 1.dp,
              color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
              shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
          if (repoInput.isEmpty()) {
            Text(
              text = stringResource(id = R.string.tv_update_repo_placeholder),
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            )
          }
          BasicTextField(
            value = repoInput,
            onValueChange = {
              repoInput = it
              browserFeedback = null
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
              color = MaterialTheme.colorScheme.onBackground,
              fontFamily = FontFamily.Monospace,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(
              keyboardType = KeyboardType.Uri,
              imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { runCheck() }),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("tv_update_repo_input"),
          )
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(14.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Button(
            onClick = runCheck,
            enabled = !isChecking,
            colors = ButtonDefaults.colors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
              focusedContainerColor = MaterialTheme.colorScheme.secondary,
              focusedContentColor = MaterialTheme.colorScheme.onSecondary,
            ),
            modifier = Modifier
              .focusRequester(checkFocus)
              .testTag("tv_update_check_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.SystemUpdate,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = stringResource(
                id = if (isChecking) R.string.tv_update_checking else R.string.tv_update_check_action,
              ),
              style = MaterialTheme.typography.labelLarge,
            )
          }

          Button(
            onClick = {
              includePrereleases = !includePrereleases
              store.setIncludePrereleases(includePrereleases)
            },
            colors = ButtonDefaults.colors(
              containerColor = if (includePrereleases) MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f) else TvGlassSurface,
              contentColor = if (includePrereleases) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onBackground,
              focusedContainerColor = MaterialTheme.colorScheme.primary,
              focusedContentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier.testTag("tv_update_prerelease_button"),
          ) {
            Text(
              text = stringResource(
                id = if (includePrereleases) R.string.tv_update_prerelease_on else R.string.tv_update_prerelease_off,
              ),
              style = MaterialTheme.typography.labelLarge,
            )
          }
        }

        Text(
          text = stringResource(id = R.string.tv_update_browser_note),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    when (val state = result) {
      is UpdateCheckResult.UpToDate -> {
        Surface(
          colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
          shape = RoundedCornerShape(18.dp),
          border = Border(BorderStroke(1.dp, TvEmerald.copy(alpha = 0.5f))),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = TvEmerald,
              modifier = Modifier.size(28.dp),
            )
            Text(
              text = stringResource(id = R.string.tv_update_up_to_date, state.latestRelease.tagName),
              style = MaterialTheme.typography.headlineSmall,
              color = TvEmerald,
              modifier = Modifier.weight(1f),
            )
            Button(
              onClick = {
                openTvReleaseUrl(context, state.latestRelease.htmlUrl) { msg ->
                  browserFeedback = msg
                }
              },
              colors = ButtonDefaults.colors(
                containerColor = TvGlassSurface,
                contentColor = MaterialTheme.colorScheme.onBackground,
                focusedContainerColor = MaterialTheme.colorScheme.primary,
                focusedContentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier.testTag("tv_update_open_release_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = stringResource(id = R.string.tv_update_open_release),
                style = MaterialTheme.typography.labelLarge,
              )
            }
          }
        }
      }

      is UpdateCheckResult.UpdateAvailable -> {
        TvReleaseCard(
          release = state.release,
          onOpenUrl = { url ->
            openTvReleaseUrl(context, url) { msg -> browserFeedback = msg }
          },
        )
      }

      is UpdateCheckResult.NoReleaseFound -> {
        Surface(
          colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
          shape = RoundedCornerShape(18.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = stringResource(id = R.string.tv_update_no_release, state.repoSlug),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(20.dp),
          )
        }
      }

      is UpdateCheckResult.Error -> {
        Surface(
          colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
          shape = RoundedCornerShape(18.dp),
          border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.ErrorOutline,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(24.dp),
            )
            Text(
              text = state.message,
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
        }
      }

      null -> Unit
    }

    if (browserFeedback != null) {
      Surface(
        colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = browserFeedback.orEmpty(),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.secondary,
          modifier = Modifier.padding(16.dp),
        )
      }
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvReleaseCard(
  release: GitHubReleaseInfo,
  onOpenUrl: (String) -> Unit,
) {
  Surface(
    colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
    shape = RoundedCornerShape(20.dp),
    border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = stringResource(
          id = if (release.isPrerelease) R.string.tv_update_available_prerelease else R.string.tv_update_available_title,
          release.tagName,
        ),
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.primary,
      )

      if (release.title.isNotBlank() && release.title != release.tagName) {
        Text(
          text = release.title,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onBackground,
        )
      }

      val dateLabel = release.publishedAt.take(10)
      if (dateLabel.isNotBlank()) {
        Text(
          text = stringResource(id = R.string.tv_update_published_date, dateLabel),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (release.body.isNotBlank()) {
        Text(
          text = release.body.take(500),
          style = MaterialTheme.typography.bodyMedium,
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
          style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
          color = MaterialTheme.colorScheme.secondary,
        )
      }

      Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (apk != null) {
          Button(
            onClick = { onOpenUrl(apk.downloadUrl) },
            colors = ButtonDefaults.colors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
              focusedContainerColor = MaterialTheme.colorScheme.secondary,
              focusedContentColor = MaterialTheme.colorScheme.onSecondary,
            ),
            modifier = Modifier.testTag("tv_update_download_apk_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Download,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = stringResource(id = R.string.tv_update_download_in_browser),
              style = MaterialTheme.typography.labelLarge,
            )
          }
        }

        Button(
          onClick = { onOpenUrl(release.htmlUrl) },
          colors = ButtonDefaults.colors(
            containerColor = TvGlassSurface,
            contentColor = MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          modifier = Modifier.testTag("tv_update_open_release_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = stringResource(id = R.string.tv_update_open_release),
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }

      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = release.htmlUrl,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

private fun openTvReleaseUrl(
  context: Context,
  url: String,
  onFeedback: (String) -> Unit,
) {
  if (!GitHubReleaseUpdater.isSafeGitHubUrl(url)) {
    onFeedback(context.getString(R.string.tv_update_unsafe_url))
    return
  }
  val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  }
  runCatching { context.startActivity(intent) }
    .onFailure { onFeedback(context.getString(R.string.tv_update_no_browser, url)) }
}
