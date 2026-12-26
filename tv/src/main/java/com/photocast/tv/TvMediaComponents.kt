package com.photocast.tv

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.photocast.shared.media.MediaItem
import com.photocast.shared.media.MediaType
import com.photocast.shared.media.TvMediaClient
import com.photocast.tv.ui.theme.TvFavoriteRose
import com.photocast.tv.ui.theme.TvGlassRail
import com.photocast.tv.ui.theme.TvGlassSurface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Menu latéral rétractable pour Android TV / Google TV.
 * Compact (icônes) quand le contenu est actif, étendu avec libellés au focus D-pad.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSideNavigationRail(
  activeSection: TvNavSection,
  onSelectSection: (TvNavSection) -> Unit,
  modifier: Modifier = Modifier,
) {
  var isRailFocused by remember { mutableStateOf(false) }
  val railWidth by animateDpAsState(
    targetValue = if (isRailFocused) 232.dp else 76.dp,
    animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f),
    label = "rail_width",
  )

  Column(
    modifier = modifier
      .fillMaxHeight()
      .width(railWidth)
      .onFocusChanged { isRailFocused = it.hasFocus }
      .background(
        Brush.horizontalGradient(
          colors = listOf(
            TvGlassRail,
            TvGlassRail.copy(alpha = if (isRailFocused) 0.96f else 0.72f),
            Color.Transparent,
          )
        )
      )
      .padding(vertical = 22.dp, horizontal = 12.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      modifier = Modifier
        .padding(start = 6.dp, bottom = 14.dp)
        .height(44.dp),
    ) {
      Image(
        painter = painterResource(id = R.drawable.icon),
        contentDescription = stringResource(id = R.string.cd_tv_icon),
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .size(38.dp)
          .clip(RoundedCornerShape(12.dp)),
      )
      AnimatedVisibility(
        visible = isRailFocused,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(100)),
      ) {
        Text(
          text = stringResource(id = R.string.app_name),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onBackground,
          maxLines = 1,
          softWrap = false,
        )
      }
    }

    TvNavSection.entries.forEach { section ->
      val isSelected = section == activeSection
      var itemFocused by remember { mutableStateOf(false) }
      val bgColor by animateColorAsState(
        targetValue = when {
          itemFocused -> MaterialTheme.colorScheme.primary
          isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
          else -> Color.Transparent
        },
        animationSpec = tween(160),
        label = "nav_bg",
      )
      val contentColor by animateColorAsState(
        targetValue = when {
          itemFocused -> MaterialTheme.colorScheme.onPrimary
          isSelected -> MaterialTheme.colorScheme.primary
          else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(160),
        label = "nav_fg",
      )
      val scale by animateFloatAsState(
        targetValue = if (itemFocused) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "nav_scale",
      )

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .graphicsLayer {
            scaleX = scale
            scaleY = scale
          }
          .clip(RoundedCornerShape(14.dp))
          .background(bgColor)
          .then(
            if (isSelected && !itemFocused) {
              Modifier.border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
              )
            } else {
              Modifier
            }
          )
          .onFocusChanged { itemFocused = it.isFocused }
          .clickable { onSelectSection(section) }
          .focusable()
          .padding(horizontal = 14.dp)
          .testTag(section.testTag),
      ) {
        Icon(
          imageVector = section.icon,
          contentDescription = stringResource(id = section.labelRes),
          tint = contentColor,
          modifier = Modifier.size(22.dp),
        )
        AnimatedVisibility(
          visible = isRailFocused,
          enter = fadeIn(tween(150)),
          exit = fadeOut(tween(90)),
        ) {
          Text(
            text = stringResource(id = section.labelRes),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (isSelected || itemFocused) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

/**
 * Grande vignette plein fond de l'accueil avec fondu croisé fluide et vignettage cinéma.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvHeroBackdrop(
  item: MediaItem?,
  mediaClient: TvMediaClient,
  modifier: Modifier = Modifier,
) {
  var backdropBitmap by remember { mutableStateOf<Bitmap?>(null) }
  var loadedItemId by remember { mutableStateOf<Long?>(null) }

  DisposableEffect(Unit) {
    onDispose {
      backdropBitmap = null
      loadedItemId = null
    }
  }

  LaunchedEffect(item?.id, mediaClient) {
    val target = item ?: return@LaunchedEffect
    if (target.id == loadedItemId && backdropBitmap != null) return@LaunchedEffect

    try {
      // 1) Miniature échantillonnée instantanée pour une transition fluide au D-pad (Dispatchers.IO)
      val decodedThumb = withContext(Dispatchers.IO) {
        val thumbBytes = runCatching {
          mediaClient.fetchThumbnail(target, targetWidth = 480, targetHeight = 270).bytes
        }.getOrNull() ?: return@withContext null
        ensureActive()
        TvBitmapDecoder.decodeSampled(thumbBytes, maxWidth = 480, maxHeight = 270)
      }
      if (decodedThumb != null) {
        backdropBitmap = decodedThumb
        loadedItemId = target.id
      }

      // 2) Amélioration douce en résolution 1280×720 max pour les photos (cache RAM partagé)
      if (target.type == MediaType.PHOTO) {
        ensureActive()
        val decodedFull = withContext(Dispatchers.IO) {
          val fullBytes = runCatching {
            mediaClient.fetchPhoto(target, maxWidth = 1280, maxHeight = 720, isPrefetch = true).bytes
          }.getOrNull() ?: return@withContext null
          ensureActive()
          TvBitmapDecoder.decodeSampled(fullBytes, maxWidth = 1280, maxHeight = 720)
        }
        if (decodedFull != null && item.id == target.id) {
          backdropBitmap = decodedFull
          loadedItemId = target.id
        }
      }
    } catch (cancel: CancellationException) {
      throw cancel
    } catch (_: Throwable) {
      // Fond non bloquant
    }
  }

  val baseBg = MaterialTheme.colorScheme.background
  val accentGlow = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)

  Box(modifier = modifier.fillMaxSize().background(baseBg)) {
    Crossfade(
      targetState = backdropBitmap,
      animationSpec = tween(durationMillis = 520),
      label = "hero_backdrop_crossfade",
      modifier = Modifier.fillMaxSize(),
    ) { bmp ->
      if (bmp != null) {
        Image(
          bitmap = bmp.asImageBitmap(),
          contentDescription = null,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 0.62f },
        )
      }
    }

    // Halo ambre discret + dégradés cinéma pour une lisibilité parfaite
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.horizontalGradient(
            0.0f to baseBg.copy(alpha = 0.96f),
            0.42f to baseBg.copy(alpha = 0.72f),
            0.82f to baseBg.copy(alpha = 0.25f),
            1.0f to baseBg.copy(alpha = 0.55f),
          )
        )
    )
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            0.0f to baseBg.copy(alpha = 0.2f),
            0.45f to baseBg.copy(alpha = 0.55f),
            0.78f to baseBg.copy(alpha = 0.94f),
            1.0f to baseBg,
          )
        )
    )
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.radialGradient(
            colors = listOf(accentGlow, Color.Transparent),
          )
        )
    )
  }
}

/**
 * Tuile média arrondie avec zoom ressort et halo lumineux au focus D-pad.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvFocusMediaCard(
  item: MediaItem,
  isFavorite: Boolean,
  isLastViewed: Boolean,
  mediaClient: TvMediaClient,
  onClick: () -> Unit,
  onFocused: () -> Unit = {},
  focusRequester: FocusRequester? = null,
  cardWidth: Dp? = null,
  aspectRatio: Float = 16f / 10f,
  thumbWidth: Int = 420,
  thumbHeight: Int = 260,
  showCaption: Boolean = true,
  modifier: Modifier = Modifier,
) {
  var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
  var hasError by remember(item.id) { mutableStateOf(false) }
  var isFocused by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()

  val scale by animateFloatAsState(
    targetValue = if (isFocused) 1.07f else 1f,
    animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
    label = "media_card_scale",
  )
  val haloAlpha by animateFloatAsState(
    targetValue = if (isFocused) 0.55f else if (isLastViewed) 0.28f else 0f,
    animationSpec = tween(durationMillis = 200),
    label = "media_card_halo",
  )
  val primaryColor = MaterialTheme.colorScheme.primary
  val haloColor = if (isFocused) primaryColor else MaterialTheme.colorScheme.secondary

  DisposableEffect(item.id, mediaClient) {
    val job: Job = scope.launch(Dispatchers.IO) {
      hasError = false
      try {
        val bytes = mediaClient.fetchThumbnail(item, targetWidth = thumbWidth, targetHeight = thumbHeight).bytes
        ensureActive()
        val decoded = TvBitmapDecoder.decodeSampled(bytes, maxWidth = thumbWidth, maxHeight = thumbHeight)
        if (decoded != null) {
          withContext(Dispatchers.Main) { bitmap = decoded }
        } else {
          withContext(Dispatchers.Main) { hasError = true }
        }
      } catch (cancel: CancellationException) {
        throw cancel
      } catch (_: Throwable) {
        withContext(Dispatchers.Main) { hasError = true }
      }
    }
    onDispose {
      job.cancel()
      mediaClient.cancelByTagPrefix("thumb_${item.id}")
      bitmap = null
    }
  }

  val corner = 18.dp
  Box(
    modifier = modifier
      .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier.fillMaxWidth())
      .aspectRatio(aspectRatio)
      .zIndex(if (isFocused) 4f else 0f)
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
      }
      .drawBehind {
        if (haloAlpha > 0.01f) {
          val outerRadius = CornerRadius(corner.toPx() + 4.dp.toPx())
          drawRoundRect(
            color = haloColor.copy(alpha = haloAlpha * 0.45f),
            cornerRadius = outerRadius,
            style = Stroke(width = 10.dp.toPx()),
          )
          drawRoundRect(
            color = haloColor.copy(alpha = haloAlpha),
            cornerRadius = CornerRadius(corner.toPx()),
            style = Stroke(width = 2.5.dp.toPx()),
          )
        }
      }
      .clip(RoundedCornerShape(corner))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
      .onFocusChanged { state ->
        isFocused = state.isFocused
        if (state.isFocused) onFocused()
      }
      .clickable(onClick = onClick)
      .focusable()
      .testTag("tv_tile_${item.id}"),
  ) {
    val bmp = bitmap
    if (bmp != null) {
      Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = item.displayName,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
      )
    } else if (hasError) {
      Column(
        modifier = Modifier.align(Alignment.Center),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.BrokenImage,
          contentDescription = stringResource(id = R.string.tv_tile_error),
          tint = MaterialTheme.colorScheme.tertiary,
          modifier = Modifier.size(28.dp),
        )
        Text(
          text = stringResource(id = R.string.tv_tile_error),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.tertiary,
        )
      }
    }

    // Badges supérieurs (favori / vidéo)
    Row(
      modifier = Modifier
        .align(Alignment.TopEnd)
        .padding(10.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (isFavorite) {
        Box(
          modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.62f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.Favorite,
            contentDescription = stringResource(id = R.string.tv_badge_favorite),
            tint = TvFavoriteRose,
            modifier = Modifier.size(16.dp),
          )
        }
      }
      if (item.type == MediaType.VIDEO) {
        val dur = formatShortDuration(item.durationMillis)
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp),
          modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = stringResource(id = R.string.tv_badge_video),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = dur.ifBlank { stringResource(id = R.string.tv_badge_video) },
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
          )
        }
      }
    }

    // Icône lecture discrète au centre pour les vidéos
    if (item.type == MediaType.VIDEO) {
      Box(
        modifier = Modifier
          .align(Alignment.Center)
          .size(if (isFocused) 52.dp else 44.dp)
          .clip(CircleShape)
          .background(Color.Black.copy(alpha = if (isFocused) 0.7f else 0.48f))
          .border(1.5.dp, Color.White.copy(alpha = 0.75f), CircleShape),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Rounded.PlayArrow,
          contentDescription = stringResource(id = R.string.tv_badge_video),
          tint = Color.White,
          modifier = Modifier.size(28.dp),
        )
      }
    }

    if (showCaption) {
      Box(
        modifier = Modifier
          .align(Alignment.BottomStart)
          .fillMaxWidth()
          .background(
            Brush.verticalGradient(
              colors = listOf(Color.Transparent, Color.Black.copy(alpha = if (isFocused) 0.88f else 0.68f))
            )
          )
          .padding(horizontal = 12.dp, vertical = 8.dp),
      ) {
        Text(
          text = item.displayName,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal,
          color = Color.White.copy(alpha = if (isFocused) 1f else 0.9f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

/**
 * Carte de groupe (Album, Par date, Lieu) avec vignette de couverture, titre et compteur.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvFocusGroupCard(
  group: MediaGroup,
  mediaClient: TvMediaClient,
  onClick: () -> Unit,
  onFocused: () -> Unit = {},
  cardWidth: Dp? = null,
  aspectRatio: Float = 16f / 10f,
  modifier: Modifier = Modifier,
) {
  var bitmap by remember(group.coverItem.id) { mutableStateOf<Bitmap?>(null) }
  var isFocused by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()

  val scale by animateFloatAsState(
    targetValue = if (isFocused) 1.06f else 1f,
    animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
    label = "group_card_scale",
  )
  val haloAlpha by animateFloatAsState(
    targetValue = if (isFocused) 0.6f else 0f,
    animationSpec = tween(200),
    label = "group_card_halo",
  )
  val primaryColor = MaterialTheme.colorScheme.primary

  DisposableEffect(group.coverItem.id, mediaClient) {
    val job: Job = scope.launch(Dispatchers.IO) {
      try {
        val bytes = mediaClient.fetchThumbnail(group.coverItem, targetWidth = 420, targetHeight = 260).bytes
        ensureActive()
        val decoded = TvBitmapDecoder.decodeSampled(bytes, maxWidth = 420, maxHeight = 260)
        if (decoded != null) {
          withContext(Dispatchers.Main) { bitmap = decoded }
        }
      } catch (cancel: CancellationException) {
        throw cancel
      } catch (_: Throwable) {
        // Vignette groupe non bloquante
      }
    }
    onDispose {
      job.cancel()
      mediaClient.cancelByTagPrefix("thumb_${group.coverItem.id}")
      bitmap = null
    }
  }

  val corner = 20.dp
  Box(
    modifier = modifier
      .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier.fillMaxWidth())
      .aspectRatio(aspectRatio)
      .zIndex(if (isFocused) 4f else 0f)
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
      }
      .drawBehind {
        if (haloAlpha > 0.01f) {
          drawRoundRect(
            color = primaryColor.copy(alpha = haloAlpha * 0.42f),
            cornerRadius = CornerRadius(corner.toPx() + 4.dp.toPx()),
            style = Stroke(width = 10.dp.toPx()),
          )
          drawRoundRect(
            color = primaryColor.copy(alpha = haloAlpha),
            cornerRadius = CornerRadius(corner.toPx()),
            style = Stroke(width = 2.5.dp.toPx()),
          )
        }
      }
      .clip(RoundedCornerShape(corner))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .onFocusChanged { state ->
        isFocused = state.isFocused
        if (state.isFocused) onFocused()
      }
      .clickable(onClick = onClick)
      .focusable()
      .testTag("tv_group_${group.key}"),
  ) {
    val bmp = bitmap
    if (bmp != null) {
      Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = group.title,
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxSize()
          .graphicsLayer { alpha = if (isFocused) 0.92f else 0.78f },
      )
    }
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))
          )
        )
    )
    Column(
      modifier = Modifier
        .align(Alignment.BottomStart)
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = group.title,
        style = MaterialTheme.typography.titleMedium,
        color = if (isFocused) MaterialTheme.colorScheme.primary else Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = stringResource(id = R.string.tv_group_count, group.items.size),
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White.copy(alpha = 0.78f),
      )
    }
  }
}

/**
 * Grille type mosaïque à rythme éditorial : 1 grande tuile (2 colonnes) intégrée de façon
 * équilibrée dans une grille 4 colonnes. Restaure fluidement le scroll et le focus D-pad
 * sur la dernière photo ou vidéo vue.
 */
@Composable
fun TvMosaicMediaGrid(
  items: List<MediaItem>,
  favoriteIds: Set<Long>,
  lastViewedItemId: Long?,
  gridState: LazyGridState,
  mediaClient: TvMediaClient,
  onOpenItem: (MediaItem) -> Unit,
  onFocusItem: (MediaItem) -> Unit = {},
  onLoadMore: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val focusRequesters = remember { HashMap<Long, FocusRequester>() }

  LaunchedEffect(lastViewedItemId, items) {
    val targetId = lastViewedItemId ?: return@LaunchedEffect
    val targetIndex = items.indexOfFirst { it.id == targetId }
    if (targetIndex >= 0) {
      runCatching { gridState.animateScrollToItem(targetIndex) }
      runCatching { focusRequesters[targetId]?.requestFocus() }
    }
  }

  LaunchedEffect(gridState, items.size, onLoadMore) {
    val loadMore = onLoadMore ?: return@LaunchedEffect
    if (items.isEmpty()) return@LaunchedEffect
    snapshotFlow {
      gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
    }.collect { lastVisible ->
      if (lastVisible >= (items.lastIndex - 16).coerceAtLeast(0)) {
        loadMore()
      }
    }
  }

  LazyVerticalGrid(
    state = gridState,
    columns = GridCells.Fixed(4),
    contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp, end = 24.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    modifier = modifier.fillMaxSize(),
  ) {
    itemsIndexed(
      items = items,
      key = { _, item -> item.id },
      span = { index, _ ->
        // Rythme mosaïque équilibré : ligne 0 [2][1][1], ligne 1 [1][1][1][1], ligne 2 [1][1][2], etc.
        val isFeatured = index % 10 == 0 || index % 10 == 7
        GridItemSpan(if (isFeatured && items.size >= 4) 2 else 1)
      },
    ) { index, item ->
      val isFeatured = (index % 10 == 0 || index % 10 == 7) && items.size >= 4
      val requester = focusRequesters.getOrPut(item.id) { FocusRequester() }
      TvFocusMediaCard(
        item = item,
        isFavorite = item.isFavorite || favoriteIds.contains(item.id),
        isLastViewed = item.id == lastViewedItemId,
        mediaClient = mediaClient,
        onClick = { onOpenItem(item) },
        onFocused = { onFocusItem(item) },
        focusRequester = requester,
        aspectRatio = if (isFeatured) 2.08f else 1.0f,
        thumbWidth = if (isFeatured) 640 else 360,
        thumbHeight = if (isFeatured) 360 else 360,
      )
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvEmptyStateCard(
  message: String,
  icon: ImageVector = Icons.Rounded.PhotoLibrary,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  actionTestTag: String? = null,
  modifier: Modifier = Modifier,
) {
  Surface(
    colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
    shape = RoundedCornerShape(22.dp),
    border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.border.copy(alpha = 0.7f))),
    modifier = modifier,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(14.dp),
      modifier = Modifier.padding(horizontal = 36.dp, vertical = 28.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
        modifier = Modifier.size(44.dp),
      )
      Text(
        text = message,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
      if (actionLabel != null && onAction != null) {
        Button(
          onClick = onAction,
          colors = ButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          modifier = if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier,
        ) {
          Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
        }
      }
    }
  }
}
