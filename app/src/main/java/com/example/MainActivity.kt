package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WifiLock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.MyApplicationTheme
import java.io.File

private const val TEMP_CACHE_DIR_NAME = "photocast_tmp"

class MainActivity : ComponentActivity() {

  private val tempCacheDir: File
    get() = File(cacheDir, TEMP_CACHE_DIR_NAME)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    purgeTempCache()
    enableEdgeToEdge()
    setContent {
      MyApplicationTheme {
        var cacheBytes by remember { mutableLongStateOf(computeCacheSizeBytes()) }
        var purgedNotice by remember { mutableStateOf(false) }

        Scaffold(
          modifier = Modifier.fillMaxSize(),
          containerColor = MaterialTheme.colorScheme.background,
          contentWindowInsets = WindowInsets.safeDrawing,
        ) { innerPadding ->
          PhotoCastOverviewScreen(
            cacheBytes = cacheBytes,
            purgedNotice = purgedNotice,
            onPurgeCache = {
              purgeTempCache()
              cacheBytes = computeCacheSizeBytes()
              purgedNotice = true
            },
            modifier = Modifier
              .fillMaxSize()
              .padding(innerPadding),
          )
        }
      }
    }
  }

  override fun onDestroy() {
    if (isFinishing) {
      purgeTempCache()
    }
    super.onDestroy()
  }

  private fun purgeTempCache(): Boolean {
    val dir = tempCacheDir
    if (!dir.exists()) return true
    return dir.deleteRecursively() && !dir.exists()
  }

  private fun computeCacheSizeBytes(): Long {
    val dir = tempCacheDir
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
  }
}

@Composable
private fun PhotoCastOverviewScreen(
  cacheBytes: Long,
  purgedNotice: Boolean,
  onPurgeCache: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val scrollState = rememberScrollState()
  val bgBrush = Brush.verticalGradient(
    colors = listOf(
      MaterialTheme.colorScheme.background,
      MaterialTheme.colorScheme.surface,
      MaterialTheme.colorScheme.background,
    )
  )

  Box(
    modifier = modifier.background(bgBrush),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier = Modifier
        .widthIn(max = 600.dp)
        .fillMaxWidth()
        .verticalScroll(scrollState)
        .padding(horizontal = 20.dp, vertical = 20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      HeroHeader()
      CacheStatusCard(
        cacheBytes = cacheBytes,
        purgedNotice = purgedNotice,
        onPurgeCache = onPurgeCache,
      )
      ModulesSection()
      AssetsPreviewCard()
      RoadmapCard()
      Spacer(modifier = Modifier.height(12.dp))
    }
  }
}

@Composable
private fun HeroHeader() {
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
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Image(
          painter = painterResource(id = R.drawable.photocast_icon),
          contentDescription = stringResource(id = R.string.cd_app_icon),
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .size(64.dp)
            .clip(RoundedCornerShape(16.dp)),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(id = R.string.app_name),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(id = R.string.app_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusPill(
          text = stringResource(id = R.string.badge_local_only),
          icon = Icons.Rounded.WifiLock,
          isPrimary = true,
        )
        StatusPill(
          text = stringResource(id = R.string.badge_step_one),
          icon = null,
          isPrimary = false,
        )
      }
    }
  }
}

@Composable
private fun StatusPill(
  text: String,
  icon: ImageVector?,
  isPrimary: Boolean,
) {
  val bg = if (isPrimary) {
    MaterialTheme.colorScheme.primaryContainer
  } else {
    MaterialTheme.colorScheme.secondaryContainer
  }
  val fg = if (isPrimary) {
    MaterialTheme.colorScheme.onPrimaryContainer
  } else {
    MaterialTheme.colorScheme.onSecondaryContainer
  }
  Surface(
    color = bg,
    shape = CircleShape,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = stringResource(id = R.string.cd_local_badge),
          tint = fg,
          modifier = Modifier.size(16.dp),
        )
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = fg,
      )
    }
  }
}

@Composable
private fun CacheStatusCard(
  cacheBytes: Long,
  purgedNotice: Boolean,
  onPurgeCache: () -> Unit,
) {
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
      Text(
        text = stringResource(id = R.string.section_cache),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = stringResource(id = R.string.cache_path_label),
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.secondary,
      )
      Text(
        text = if (cacheBytes == 0L) {
          stringResource(id = R.string.cache_status_empty)
        } else {
          stringResource(id = R.string.cache_status_bytes, cacheBytes)
        },
        style = MaterialTheme.typography.bodyMedium,
        color = EmeraldOk,
      )
      AnimatedVisibility(visible = purgedNotice) {
        Text(
          text = stringResource(id = R.string.cache_purged_feedback),
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      Button(
        onClick = onPurgeCache,
        colors = ButtonDefaults.buttonColors(
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("purge_cache_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.CleaningServices,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(id = R.string.cache_purge_action),
          style = MaterialTheme.typography.labelLarge,
        )
      }
    }
  }
}

@Composable
private fun ModulesSection() {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(
      text = stringResource(id = R.string.section_modules),
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onBackground,
    )
    ModuleItem(
      icon = Icons.Rounded.PhoneAndroid,
      title = stringResource(id = R.string.module_phone_title),
      description = stringResource(id = R.string.module_phone_desc),
    )
    ModuleItem(
      icon = Icons.Rounded.Tv,
      title = stringResource(id = R.string.module_tv_title),
      description = stringResource(id = R.string.module_tv_desc),
    )
    ModuleItem(
      icon = Icons.Rounded.FolderShared,
      title = stringResource(id = R.string.module_shared_title),
      description = stringResource(id = R.string.module_shared_desc),
    )
  }
}

@Composable
private fun ModuleItem(
  icon: ImageVector,
  title: String,
  description: String,
) {
  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalAlignment = Alignment.Top,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.size(44.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
          )
        }
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = description,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun AssetsPreviewCard() {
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
      Text(
        text = stringResource(id = R.string.section_assets),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Image(
        painter = painterResource(id = R.drawable.photocast_banner),
        contentDescription = stringResource(id = R.string.cd_tv_banner),
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(16f / 9f)
          .clip(RoundedCornerShape(12.dp)),
      )
      AssetPathLine(stringResource(id = R.string.asset_icon_phone))
      AssetPathLine(stringResource(id = R.string.asset_icon_tv))
      AssetPathLine(stringResource(id = R.string.asset_banner_tv))
    }
  }
}

@Composable
private fun AssetPathLine(path: String) {
  Text(
    text = path,
    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = 2,
    overflow = TextOverflow.Ellipsis,
  )
}

@Composable
private fun RoadmapCard() {
  val steps = listOf(
    stringResource(id = R.string.step_1_label) to true,
    stringResource(id = R.string.step_2_label) to false,
    stringResource(id = R.string.step_3_label) to false,
    stringResource(id = R.string.step_4_label) to false,
    stringResource(id = R.string.step_5_label) to false,
    stringResource(id = R.string.step_6_label) to false,
  )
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
      Text(
        text = stringResource(id = R.string.section_roadmap),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      steps.forEach { (label, completed) ->
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = if (completed) {
              Icons.Rounded.CheckCircle
            } else {
              Icons.Rounded.RadioButtonUnchecked
            },
            contentDescription = null,
            tint = if (completed) EmeraldOk else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (completed) {
              MaterialTheme.colorScheme.onSurface
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
          )
        }
      }
    }
  }
}
