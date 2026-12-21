package com.photocast.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.WifiLock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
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
import com.photocast.shared.PhotoCastCacheManager
import com.photocast.shared.PhotoCastConstants
import com.photocast.tv.ui.theme.PhotoCastTvTheme
import com.photocast.tv.ui.theme.TvEmerald

class MainActivity : ComponentActivity() {

  private val cacheManager: PhotoCastCacheManager
    get() = (application as PhotoCastTvApp).cacheManager

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    cacheManager.purgeAll()
    setContent {
      PhotoCastTvTheme {
        var cacheBytes by remember { mutableLongStateOf(cacheManager.sizeBytes()) }
        var purgedNotice by remember { mutableStateOf(false) }

        TvStartScreen(
          cacheBytes = cacheBytes,
          purgedNotice = purgedNotice,
          onPurgeCache = {
            cacheManager.purgeAll()
            cacheBytes = cacheManager.sizeBytes()
            purgedNotice = true
          },
        )
      }
    }
  }

  override fun onStop() {
    // Sur TV, purge immédiate dès que l'application quitte l'écran.
    cacheManager.purgeAll()
    super.onStop()
  }

  override fun onDestroy() {
    cacheManager.purgeAll()
    super.onDestroy()
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvStartScreen(
  cacheBytes: Long,
  purgedNotice: Boolean,
  onPurgeCache: () -> Unit,
) {
  val purgeFocusRequester = remember { FocusRequester() }

  LaunchedEffect(Unit) {
    purgeFocusRequester.requestFocus()
  }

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
      .background(bgBrush)
      .padding(horizontal = 56.dp, vertical = 40.dp),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(48.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(
        modifier = Modifier.weight(1.1f),
        verticalArrangement = Arrangement.spacedBy(16.dp),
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
              text = stringResource(id = R.string.app_name),
              style = MaterialTheme.typography.displaySmall,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
              text = stringResource(id = R.string.tv_role),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.WifiLock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = stringResource(id = R.string.badge_local),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
          )
        }

        Text(
          text = stringResource(id = R.string.tv_status_ready),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onBackground,
        )

        Surface(
          colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
          shape = RoundedCornerShape(16.dp),
          border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f))),
        ) {
          Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = stringResource(
                id = R.string.tv_cache_path,
                PhotoCastConstants.TEMP_CACHE_DIR_NAME,
              ),
              style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
              color = MaterialTheme.colorScheme.secondary,
            )
            Text(
              text = if (cacheBytes == 0L) {
                stringResource(id = R.string.tv_cache_empty)
              } else {
                stringResource(id = R.string.tv_cache_bytes, cacheBytes)
              },
              style = MaterialTheme.typography.bodyMedium,
              color = TvEmerald,
            )
            if (purgedNotice) {
              Text(
                text = stringResource(id = R.string.tv_cache_purged),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
          Button(
            onClick = onPurgeCache,
            colors = ButtonDefaults.colors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
              focusedContainerColor = MaterialTheme.colorScheme.onBackground,
              focusedContentColor = MaterialTheme.colorScheme.background,
            ),
            modifier = Modifier
              .focusRequester(purgeFocusRequester)
              .testTag("tv_purge_cache_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.CleaningServices,
              contentDescription = null,
              modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = stringResource(id = R.string.tv_action_purge),
              style = MaterialTheme.typography.labelLarge,
            )
          }

          Text(
            text = stringResource(id = R.string.tv_dpad_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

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
