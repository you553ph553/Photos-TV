package com.photocast.tv

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.photocast.shared.media.MediaItem
import com.photocast.shared.media.MediaType
import com.photocast.shared.media.TvMediaClient
import com.photocast.tv.ui.theme.TvEmerald
import com.photocast.tv.ui.theme.TvFavoriteRose
import com.photocast.tv.ui.theme.TvGlassSurface

/**
 * Écran d'accueil TV "WOW" :
 * - Bandeau héros en haut reflétant le média actuellement focalisé.
 * - 6 rangées horizontales : Récents, Favoris, Albums, Par date, Vidéos, Lieux.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvHomeShowcase(
  phoneName: String,
  items: List<MediaItem>,
  favoriteIds: Set<Long>,
  heroItem: MediaItem?,
  lastViewedItemId: Long?,
  mediaClient: TvMediaClient,
  onFocusItem: (MediaItem) -> Unit,
  onOpenItem: (MediaItem, List<MediaItem>) -> Unit,
  onOpenGroup: (MediaGroup) -> Unit,
  onToggleFavorite: (Long) -> Unit,
  onStartSlideshow: () -> Unit,
) {
  val todayLabel = stringResource(id = R.string.tv_group_today)
  val weekLabel = stringResource(id = R.string.tv_group_this_week)
  val unknownDateLabel = stringResource(id = R.string.tv_group_unknown_date)

  val recentItems = remember(items) { items.take(24) }
  val favoriteItems = remember(items, favoriteIds) {
    items.filter { it.isFavorite || favoriteIds.contains(it.id) }
  }
  val albumGroups = remember(items) { groupMediaByAlbum(items) }
  val dateGroups = remember(items, todayLabel, weekLabel, unknownDateLabel) {
    groupMediaByDate(items, todayLabel, weekLabel, unknownDateLabel)
  }
  val videoItems = remember(items) { items.filter { it.type == MediaType.VIDEO } }
  val locationGroups = remember(items) { groupMediaByLocation(items) }

  val recentsListState = rememberLazyListState()
  val recentFocusRequesters = remember { HashMap<Long, FocusRequester>() }

  LaunchedEffect(lastViewedItemId, recentItems) {
    val targetId = lastViewedItemId ?: return@LaunchedEffect
    val idx = recentItems.indexOfFirst { it.id == targetId }
    if (idx >= 0) {
      runCatching { recentsListState.animateScrollToItem(idx) }
      runCatching { recentFocusRequesters[targetId]?.requestFocus() }
    }
  }

  val activeHero = heroItem ?: recentItems.firstOrNull()
  val activeHeroIsFav = activeHero?.let { it.isFavorite || favoriteIds.contains(it.id) } == true

  LazyColumn(
    contentPadding = PaddingValues(top = 24.dp, bottom = 44.dp),
    verticalArrangement = Arrangement.spacedBy(26.dp),
    modifier = Modifier
      .fillMaxSize()
      .testTag("tv_home_showcase"),
  ) {
    // 1) Bandeau Héros cinématographique
    item(key = "hero_banner") {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(end = 40.dp, top = 8.dp, bottom = 6.dp)
          .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 360f)),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (activeHero != null) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            HeroPill(
              text = activeHero.albumName.ifBlank { phoneName },
              containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
              contentColor = MaterialTheme.colorScheme.primary,
            )
            if (activeHero.type == MediaType.VIDEO) {
              val dur = formatShortDuration(activeHero.durationMillis)
              HeroPill(
                text = if (dur.isNotBlank()) "VIDÉO • $dur" else stringResource(id = R.string.tv_badge_video),
                containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.22f),
                contentColor = MaterialTheme.colorScheme.secondary,
              )
            }
            if (activeHeroIsFav) {
              HeroPill(
                text = stringResource(id = R.string.tv_badge_favorite),
                containerColor = TvFavoriteRose.copy(alpha = 0.22f),
                contentColor = TvFavoriteRose,
              )
            }
            Text(
              text = phoneName,
              style = MaterialTheme.typography.bodyMedium,
              color = TvEmerald,
            )
          }

          Text(
            text = activeHero.displayName,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )

          val meta = buildList {
            val d = formatFrenchDate(activeHero.dateTakenMillis)
            if (d.isNotBlank()) add(d)
            if (activeHero.width > 0 && activeHero.height > 0) {
              add("${activeHero.width}×${activeHero.height}")
            }
            activeHero.locationLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
          }.joinToString("  •  ")

          if (meta.isNotBlank()) {
            Text(
              text = meta,
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Spacer(modifier = Modifier.height(6.dp))

          Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
              onClick = { onOpenItem(activeHero, items) },
              colors = ButtonDefaults.colors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                focusedContainerColor = MaterialTheme.colorScheme.onBackground,
                focusedContentColor = MaterialTheme.colorScheme.background,
              ),
              modifier = Modifier.testTag("tv_hero_open_button"),
            ) {
              Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(id = R.string.tv_action_open), style = MaterialTheme.typography.labelLarge)
            }

            Button(
              onClick = onStartSlideshow,
              colors = ButtonDefaults.colors(
                containerColor = TvGlassSurface,
                contentColor = MaterialTheme.colorScheme.onBackground,
                focusedContainerColor = MaterialTheme.colorScheme.primary,
                focusedContentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier.testTag("tv_hero_slideshow_button"),
            ) {
              Icon(imageVector = Icons.Rounded.Slideshow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(text = stringResource(id = R.string.tv_action_slideshow), style = MaterialTheme.typography.labelLarge)
            }

            Button(
              onClick = { onToggleFavorite(activeHero.id) },
              colors = ButtonDefaults.colors(
                containerColor = if (activeHeroIsFav) TvFavoriteRose.copy(alpha = 0.24f) else TvGlassSurface,
                contentColor = if (activeHeroIsFav) TvFavoriteRose else MaterialTheme.colorScheme.onBackground,
                focusedContainerColor = MaterialTheme.colorScheme.primary,
                focusedContentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier.testTag("tv_hero_favorite_button"),
            ) {
              Icon(
                imageVector = if (activeHeroIsFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = stringResource(
                  id = if (activeHeroIsFav) R.string.tv_action_favorited else R.string.tv_action_favorite,
                ),
                style = MaterialTheme.typography.labelLarge,
              )
            }
          }
        }
      }
    }

    // 2) Rangée : Récents
    item(key = "row_recents") {
      TvSectionRowHeader(
        title = stringResource(id = R.string.tv_row_recents),
        icon = Icons.Rounded.History,
        count = recentItems.size,
      )
      Spacer(modifier = Modifier.height(10.dp))
      LazyRow(
        state = recentsListState,
        contentPadding = PaddingValues(end = 40.dp, top = 8.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        items(items = recentItems, key = { "recent_${it.id}" }) { item ->
          val requester = recentFocusRequesters.getOrPut(item.id) { FocusRequester() }
          TvFocusMediaCard(
            item = item,
            isFavorite = item.isFavorite || favoriteIds.contains(item.id),
            isLastViewed = item.id == lastViewedItemId,
            mediaClient = mediaClient,
            cardWidth = 248.dp,
            aspectRatio = 16f / 10f,
            focusRequester = requester,
            onFocused = { onFocusItem(item) },
            onClick = { onOpenItem(item, recentItems) },
          )
        }
      }
    }

    // 3) Rangée : Favoris
    item(key = "row_favorites") {
      TvSectionRowHeader(
        title = stringResource(id = R.string.tv_row_favorites),
        icon = Icons.Rounded.Favorite,
        count = favoriteItems.size,
        accentColor = TvFavoriteRose,
      )
      Spacer(modifier = Modifier.height(10.dp))
      if (favoriteItems.isEmpty()) {
        RowHintCard(
          text = stringResource(id = R.string.tv_row_favorites_empty),
          icon = Icons.Rounded.FavoriteBorder,
        )
      } else {
        LazyRow(
          contentPadding = PaddingValues(end = 40.dp, top = 8.dp, bottom = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          items(items = favoriteItems, key = { "fav_${it.id}" }) { item ->
            TvFocusMediaCard(
              item = item,
              isFavorite = true,
              isLastViewed = item.id == lastViewedItemId,
              mediaClient = mediaClient,
              cardWidth = 236.dp,
              aspectRatio = 16f / 10f,
              onFocused = { onFocusItem(item) },
              onClick = { onOpenItem(item, favoriteItems) },
            )
          }
        }
      }
    }

    // 4) Rangée : Albums
    item(key = "row_albums") {
      TvSectionRowHeader(
        title = stringResource(id = R.string.tv_row_albums),
        icon = Icons.Rounded.Folder,
        count = albumGroups.size,
      )
      Spacer(modifier = Modifier.height(10.dp))
      LazyRow(
        contentPadding = PaddingValues(end = 40.dp, top = 8.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        items(items = albumGroups, key = { it.key }) { group ->
          TvFocusGroupCard(
            group = group,
            mediaClient = mediaClient,
            cardWidth = 248.dp,
            onFocused = { onFocusItem(group.coverItem) },
            onClick = { onOpenGroup(group) },
          )
        }
      }
    }

    // 5) Rangée : Par date
    item(key = "row_by_date") {
      TvSectionRowHeader(
        title = stringResource(id = R.string.tv_row_by_date),
        icon = Icons.Rounded.CalendarMonth,
        count = dateGroups.size,
      )
      Spacer(modifier = Modifier.height(10.dp))
      LazyRow(
        contentPadding = PaddingValues(end = 40.dp, top = 8.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        items(items = dateGroups, key = { it.key }) { group ->
          TvFocusGroupCard(
            group = group,
            mediaClient = mediaClient,
            cardWidth = 236.dp,
            onFocused = { onFocusItem(group.coverItem) },
            onClick = { onOpenGroup(group) },
          )
        }
      }
    }

    // 6) Rangée : Vidéos
    item(key = "row_videos") {
      TvSectionRowHeader(
        title = stringResource(id = R.string.tv_row_videos),
        icon = Icons.Rounded.VideoLibrary,
        count = videoItems.size,
        accentColor = MaterialTheme.colorScheme.secondary,
      )
      Spacer(modifier = Modifier.height(10.dp))
      if (videoItems.isEmpty()) {
        RowHintCard(
          text = stringResource(id = R.string.tv_row_videos_empty),
          icon = Icons.Rounded.VideoLibrary,
        )
      } else {
        LazyRow(
          contentPadding = PaddingValues(end = 40.dp, top = 8.dp, bottom = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          items(items = videoItems, key = { "vid_${it.id}" }) { item ->
            TvFocusMediaCard(
              item = item,
              isFavorite = item.isFavorite || favoriteIds.contains(item.id),
              isLastViewed = item.id == lastViewedItemId,
              mediaClient = mediaClient,
              cardWidth = 264.dp,
              aspectRatio = 16f / 9f,
              onFocused = { onFocusItem(item) },
              onClick = { onOpenItem(item, videoItems) },
            )
          }
        }
      }
    }

    // 7) Rangée : Lieux (données GPS réelles uniquement — aucune donnée simulée)
    item(key = "row_locations") {
      TvSectionRowHeader(
        title = stringResource(id = R.string.tv_row_locations),
        icon = Icons.Rounded.LocationOn,
        count = locationGroups.size,
      )
      Spacer(modifier = Modifier.height(10.dp))
      if (locationGroups.isEmpty()) {
        RowHintCard(
          text = stringResource(id = R.string.tv_row_locations_empty),
          icon = Icons.Rounded.LocationOn,
        )
      } else {
        LazyRow(
          contentPadding = PaddingValues(end = 40.dp, top = 8.dp, bottom = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          items(items = locationGroups, key = { it.key }) { group ->
            TvFocusGroupCard(
              group = group,
              mediaClient = mediaClient,
              cardWidth = 236.dp,
              onFocused = { onFocusItem(group.coverItem) },
              onClick = { onOpenGroup(group) },
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvAlbumsSection(
  groups: List<MediaGroup>,
  mediaClient: TvMediaClient,
  onOpenGroup: (MediaGroup) -> Unit,
  onFocusItem: (MediaItem) -> Unit,
) {
  if (groups.isEmpty()) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      TvEmptyStateCard(
        message = stringResource(id = R.string.tv_empty_albums),
        icon = Icons.Rounded.Folder,
      )
    }
    return
  }

  LazyVerticalGrid(
    columns = GridCells.Fixed(3),
    contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp, end = 28.dp),
    horizontalArrangement = Arrangement.spacedBy(20.dp),
    verticalArrangement = Arrangement.spacedBy(20.dp),
    modifier = Modifier.fillMaxSize().testTag("tv_albums_grid"),
  ) {
    items(items = groups, key = { it.key }) { group ->
      TvFocusGroupCard(
        group = group,
        mediaClient = mediaClient,
        aspectRatio = 16f / 10f,
        onFocused = { onFocusItem(group.coverItem) },
        onClick = { onOpenGroup(group) },
      )
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSearchSection(
  items: List<MediaItem>,
  favoriteIds: Set<Long>,
  lastViewedItemId: Long?,
  mediaClient: TvMediaClient,
  onOpenItem: (MediaItem, List<MediaItem>) -> Unit,
  onFocusItem: (MediaItem) -> Unit,
) {
  var query by remember { mutableStateOf("") }
  var activeFilter by remember { mutableStateOf(SearchFilter.ALL) }
  val gridState = rememberLazyGridState()
  val searchFieldFocus = remember { FocusRequester() }
  var fieldFocused by remember { mutableStateOf(false) }

  val filteredItems = remember(items, query, activeFilter, favoriteIds) {
    val q = query.trim().lowercase()
    items.filter { item ->
      val typeOk = when (activeFilter) {
        SearchFilter.ALL -> true
        SearchFilter.PHOTOS -> item.type == MediaType.PHOTO
        SearchFilter.VIDEOS -> item.type == MediaType.VIDEO
        SearchFilter.FAVORITES -> item.isFavorite || favoriteIds.contains(item.id)
      }
      if (!typeOk) return@filter false
      if (q.isEmpty()) return@filter true
      val dateStr = formatFrenchDate(item.dateTakenMillis).lowercase()
      val monthStr = formatFrenchMonthYear(item.dateTakenMillis).lowercase()
      item.displayName.lowercase().contains(q) ||
        item.albumName.lowercase().contains(q) ||
        dateStr.contains(q) ||
        monthStr.contains(q) ||
        (item.locationLabel?.lowercase()?.contains(q) == true)
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(end = 24.dp)
      .testTag("tv_search_section"),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
          .weight(1f)
          .height(52.dp)
          .clip(RoundedCornerShape(16.dp))
          .background(TvGlassSurface)
          .border(
            width = if (fieldFocused) 2.dp else 1.dp,
            color = if (fieldFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.border,
            shape = RoundedCornerShape(16.dp),
          )
          .padding(horizontal = 18.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Search,
          contentDescription = null,
          tint = if (fieldFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(22.dp),
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
          if (query.isEmpty()) {
            Text(
              text = stringResource(id = R.string.tv_search_placeholder),
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {}),
            modifier = Modifier
              .fillMaxWidth()
              .focusRequester(searchFieldFocus)
              .onFocusChanged { fieldFocused = it.isFocused }
              .testTag("tv_search_input"),
          )
        }
        if (query.isNotEmpty()) {
          Box(
            modifier = Modifier
              .size(48.dp)
              .clip(RoundedCornerShape(12.dp))
              .clickable { query = "" }
              .focusable()
              .testTag("tv_search_clear_button"),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.Clear,
              contentDescription = stringResource(id = R.string.tv_action_clear_journal),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      Text(
        text = stringResource(id = R.string.tv_search_results_count, filteredItems.size),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.secondary,
      )
    }

    LazyRow(
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      items(SearchFilter.entries) { filter ->
        val selected = filter == activeFilter
        Button(
          onClick = { activeFilter = filter },
          colors = ButtonDefaults.colors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else TvGlassSurface,
            contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          modifier = Modifier.testTag(filter.testTag),
        ) {
          Text(text = stringResource(id = filter.labelRes), style = MaterialTheme.typography.labelLarge)
        }
      }
    }

    if (filteredItems.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        TvEmptyStateCard(
          message = stringResource(id = R.string.tv_search_empty),
          icon = Icons.Rounded.Search,
        )
      }
    } else {
      TvMosaicMediaGrid(
        items = filteredItems,
        favoriteIds = favoriteIds,
        lastViewedItemId = lastViewedItemId,
        gridState = gridState,
        mediaClient = mediaClient,
        onOpenItem = { item -> onOpenItem(item, filteredItems) },
        onFocusItem = onFocusItem,
      )
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSettingsSection(
  phoneName: String,
  photoCount: Int,
  videoCount: Int,
  albumCount: Int,
  showMetrics: Boolean,
  onToggleMetrics: () -> Unit,
  onRefresh: () -> Unit,
  onOpenJournal: () -> Unit,
  onOpenUpdates: () -> Unit,
  onDisconnect: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(end = 40.dp)
      .testTag("tv_settings_section"),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    Surface(
      colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
      shape = RoundedCornerShape(22.dp),
      border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.border.copy(alpha = 0.7f))),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.VerifiedUser,
            contentDescription = null,
            tint = TvEmerald,
            modifier = Modifier.size(26.dp),
          )
          Text(
            text = stringResource(id = R.string.tv_settings_session_title),
            style = MaterialTheme.typography.titleMedium,
            color = TvEmerald,
          )
        }
        Text(
          text = stringResource(id = R.string.tv_settings_session_detail, phoneName),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text = stringResource(id = R.string.tv_settings_stats, photoCount, videoCount, albumCount),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.secondary,
        )
        Text(
          text = stringResource(id = R.string.tv_settings_favorites_note),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Text(
      text = stringResource(id = R.string.tv_settings_actions_title),
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onBackground,
    )

    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
      Button(
        onClick = onRefresh,
        colors = ButtonDefaults.colors(
          containerColor = TvGlassSurface,
          contentColor = MaterialTheme.colorScheme.onBackground,
          focusedContainerColor = MaterialTheme.colorScheme.primary,
          focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier.testTag("tv_refresh_button"),
      ) {
        Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(id = R.string.tv_action_refresh), style = MaterialTheme.typography.labelLarge)
      }

      Button(
        onClick = onToggleMetrics,
        colors = ButtonDefaults.colors(
          containerColor = if (showMetrics) MaterialTheme.colorScheme.secondary else TvGlassSurface,
          contentColor = if (showMetrics) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onBackground,
          focusedContainerColor = MaterialTheme.colorScheme.primary,
          focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier.testTag("tv_metrics_toggle_button"),
      ) {
        Icon(imageVector = Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(
            id = if (showMetrics) R.string.tv_action_metrics_on else R.string.tv_action_metrics_off,
          ),
          style = MaterialTheme.typography.labelLarge,
        )
      }

      Button(
        onClick = onOpenJournal,
        colors = ButtonDefaults.colors(
          containerColor = TvGlassSurface,
          contentColor = MaterialTheme.colorScheme.onBackground,
          focusedContainerColor = MaterialTheme.colorScheme.primary,
          focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier.testTag("tv_journal_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(id = R.string.tv_action_journal), style = MaterialTheme.typography.labelLarge)
      }

      Button(
        onClick = onOpenUpdates,
        colors = ButtonDefaults.colors(
          containerColor = TvGlassSurface,
          contentColor = MaterialTheme.colorScheme.onBackground,
          focusedContainerColor = MaterialTheme.colorScheme.primary,
          focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier.testTag("tv_settings_updates_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.SystemUpdate,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(id = R.string.tv_action_updates), style = MaterialTheme.typography.labelLarge)
      }

      Button(
        onClick = onDisconnect,
        colors = ButtonDefaults.colors(
          containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f),
          contentColor = MaterialTheme.colorScheme.tertiary,
          focusedContainerColor = MaterialTheme.colorScheme.tertiary,
          focusedContentColor = MaterialTheme.colorScheme.onTertiary,
        ),
        modifier = Modifier.testTag("tv_disconnect_button"),
      ) {
        Icon(imageVector = Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(id = R.string.tv_action_disconnect), style = MaterialTheme.typography.labelLarge)
      }
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvSectionRowHeader(
  title: String,
  icon: ImageVector,
  count: Int,
  accentColor: Color = MaterialTheme.colorScheme.primary,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = accentColor,
      modifier = Modifier.size(22.dp),
    )
    Text(
      text = title,
      style = MaterialTheme.typography.headlineSmall,
      color = MaterialTheme.colorScheme.onBackground,
    )
    if (count > 0) {
      Box(
        modifier = Modifier
          .clip(RoundedCornerShape(10.dp))
          .background(accentColor.copy(alpha = 0.16f))
          .padding(horizontal = 9.dp, vertical = 2.dp),
      ) {
        Text(
          text = count.toString(),
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.SemiBold,
          color = accentColor,
        )
      }
    }
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HeroPill(
  text: String,
  containerColor: Color,
  contentColor: Color,
) {
  Box(
    modifier = Modifier
      .clip(RoundedCornerShape(10.dp))
      .background(containerColor)
      .padding(horizontal = 10.dp, vertical = 4.dp),
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = FontWeight.SemiBold,
      color = contentColor,
    )
  }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RowHintCard(
  text: String,
  icon: ImageVector,
) {
  Surface(
    colors = SurfaceDefaults.colors(containerColor = TvGlassSurface),
    shape = RoundedCornerShape(18.dp),
    border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.border.copy(alpha = 0.55f))),
    modifier = Modifier
      .padding(end = 40.dp)
      .fillMaxWidth(),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(22.dp),
      )
      Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
