package com.example.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppLanguage
import com.example.data.CategoryItem
import com.example.data.ChannelItem
import com.example.ui.RrUiState
import com.example.ui.components.ChannelLogoBox
import com.example.ui.theme.RrCrimson
import com.example.ui.theme.RrGold
import com.example.ui.theme.RrObsidianCard
import com.example.ui.theme.RrTextMuted

private fun isOkKey(event: KeyEvent): Boolean =
  event.type == KeyEventType.KeyUp &&
    (event.key == Key.DirectionCenter ||
      event.key == Key.Enter ||
      event.key == Key.NumPadEnter)

@Composable
fun TvChannelsDrawer(
  state: RrUiState,
  onSelectChannel: (ChannelItem) -> Unit,
  onToggleFavorite: (ChannelItem) -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onShowAllChannels: () -> Unit,
  onOpenCategories: () -> Unit,
  onOpenSettings: () -> Unit,
  onRetryPlaylist: () -> Unit,
  onDismiss: () -> Unit,
) {
  BackHandler(enabled = true) { onDismiss() }

  val bn = state.language == AppLanguage.BN
  var showSearchField by remember { mutableStateOf(false) }

  val filtered =
    remember(state.channels, state.activeCategory, state.searchQuery, state.favoriteKeys) {
      val q = state.searchQuery.trim()
      val base =
        when (state.activeCategory) {
          "All" -> state.channels
          "Favorites" -> state.channels.filter { state.favoriteKeys.contains(it.normKey) }
          else -> state.channels.filter { it.group.equals(state.activeCategory, ignoreCase = true) }
        }
      if (q.isEmpty()) base
      else base.filter { it.name.contains(q, ignoreCase = true) || it.group.contains(q, ignoreCase = true) }
    }

  val activeIndex =
    remember(filtered, state.currentChannel) {
      filtered.indexOfFirst { it.id == state.currentChannel?.id }.coerceAtLeast(0)
    }
  val listState = rememberLazyListState()
  val activeItemFocus = remember { FocusRequester() }
  val headerFocus = remember { FocusRequester() }

  LaunchedEffect(filtered.size, activeIndex) {
    if (filtered.isNotEmpty()) {
      listState.scrollToItem(activeIndex.coerceAtMost(filtered.lastIndex))
      runCatching { activeItemFocus.requestFocus() }
    } else {
      runCatching { headerFocus.requestFocus() }
    }
  }

  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.56f))
        .clickable(onClick = onDismiss)
        .onKeyEvent { ev ->
          if (ev.type == KeyEventType.KeyUp && ev.key == Key.Back) {
            onDismiss()
            true
          } else {
            false
          }
        }
        .testTag("tv_channels_drawer"),
  ) {
    Surface(
      shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
      color = Color.Transparent,
      border = BorderStroke(1.2.dp, RrCrimson.copy(alpha = 0.5f)),
      modifier =
        Modifier
          .width(390.dp)
          .fillMaxHeight()
          .background(
            Brush.verticalGradient(
              colors = listOf(Color(0xF5180A12), Color(0xF50B0509)),
            ),
            RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
          )
          .safeDrawingPadding()
          .clickable(enabled = false, onClick = {}),
    ) {
      Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Image(
              painter = painterResource(R.drawable.rr_logo),
              contentDescription = null,
              modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)),
            )
            Column {
              Text(
                text = "RR LIVE TV",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                color = Color.White,
              )
              Text(
                text = "${state.activeCategory} (${filtered.size})",
                style = MaterialTheme.typography.labelSmall,
                color = RrGold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TvRoundIconButton(
              onClick = { showSearchField = !showSearchField },
              testTag = "tv_drawer_search_toggle",
              modifier = Modifier.focusRequester(headerFocus),
            ) { tint ->
              Icon(Icons.Rounded.Search, contentDescription = "Search", tint = tint, modifier = Modifier.size(20.dp))
            }
            TvRoundIconButton(
              onClick = onOpenCategories,
              testTag = "tv_drawer_categories_btn",
            ) { tint ->
              Icon(
                painter = painterResource(R.drawable.ic_category),
                contentDescription = "Categories",
                tint = tint,
                modifier = Modifier.size(19.dp),
              )
            }
            TvRoundIconButton(
              onClick = onOpenSettings,
              testTag = "tv_drawer_settings_btn",
            ) { tint ->
              Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = tint, modifier = Modifier.size(20.dp))
            }
            TvRoundIconButton(
              onClick = onDismiss,
              testTag = "tv_drawer_close_btn",
            ) { tint ->
              Icon(Icons.Rounded.Close, contentDescription = "Close", tint = tint, modifier = Modifier.size(20.dp))
            }
          }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (showSearchField) {
          OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchQueryChange,
            singleLine = true,
            placeholder = {
              Text(if (bn) "চ্যানেল খুঁজুন..." else "Search channel...", color = RrTextMuted)
            },
            trailingIcon = {
              if (state.searchQuery.isNotEmpty()) {
                TvRoundIconButton(onClick = { onSearchQueryChange("") }, testTag = "tv_search_clear") { tint ->
                  Icon(Icons.Rounded.Clear, contentDescription = "Clear", tint = tint, modifier = Modifier.size(18.dp))
                }
              }
            },
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = RrGold,
                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = RrGold,
              ),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("tv_search_input"),
          )
        }

        when {
          state.isLoadingPlaylist && state.channels.isEmpty() -> {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
              Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(color = RrCrimson)
                Text(if (bn) "চ্যানেল লোড হচ্ছে..." else "Loading channels...", color = RrTextMuted)
              }
            }
          }
          filtered.isEmpty() -> {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
              Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                  text = state.playlistError ?: if (bn) "কোনো চ্যানেল পাওয়া যায়নি" else "No channels found",
                  color = RrTextMuted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  if (state.activeCategory != "All") {
                    OutlinedButton(
                      onClick = onShowAllChannels,
                      modifier = Modifier.heightIn(min = 48.dp).testTag("tv_show_all_channels"),
                    ) {
                      Text(if (bn) "সব চ্যানেল" else "Show All", color = Color.White)
                    }
                  }
                  OutlinedButton(
                    onClick = onRetryPlaylist,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("tv_retry_playlist"),
                  ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = RrGold, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (bn) "রিফ্রেশ" else "Retry", color = Color.White)
                  }
                }
              }
            }
          }
          else -> {
            LazyColumn(
              state = listState,
              contentPadding = PaddingValues(vertical = 4.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
              modifier = Modifier.weight(1f).fillMaxWidth().testTag("tv_channels_list"),
            ) {
              itemsIndexed(filtered, key = { _, ch -> ch.id }) { index, channel ->
                val isActive = state.currentChannel?.id == channel.id
                val isFav = state.favoriteKeys.contains(channel.normKey)
                val rowModifier =
                  if (index == activeIndex) Modifier.focusRequester(activeItemFocus) else Modifier
                TvChannelRow(
                  index = index + 1,
                  channel = channel,
                  isActive = isActive,
                  isFav = isFav,
                  onSelect = { onSelectChannel(channel) },
                  onToggleFavorite = { onToggleFavorite(channel) },
                  modifier = rowModifier,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun TvCategoriesDrawer(
  categories: List<CategoryItem>,
  activeCategory: String,
  language: AppLanguage,
  onSelectCategory: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  BackHandler(enabled = true) { onDismiss() }

  val bn = language == AppLanguage.BN
  val activeIdx =
    remember(categories, activeCategory) {
      categories.indexOfFirst { it.name == activeCategory }.coerceAtLeast(0)
    }
  val listState = rememberLazyListState()
  val activeFocus = remember { FocusRequester() }

  LaunchedEffect(categories.size, activeIdx) {
    if (categories.isNotEmpty()) {
      listState.scrollToItem(activeIdx.coerceAtMost(categories.lastIndex))
      runCatching { activeFocus.requestFocus() }
    }
  }

  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.56f))
        .clickable(onClick = onDismiss)
        .onKeyEvent { ev ->
          if (ev.type == KeyEventType.KeyUp && ev.key == Key.Back) {
            onDismiss()
            true
          } else {
            false
          }
        }
        .testTag("tv_categories_drawer"),
  ) {
    Surface(
      shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
      color = RrObsidianCard.copy(alpha = 0.96f),
      border = BorderStroke(1.2.dp, RrCrimson.copy(alpha = 0.55f)),
      modifier =
        Modifier
          .align(Alignment.CenterEnd)
          .width(330.dp)
          .fillMaxHeight()
          .safeDrawingPadding()
          .clickable(enabled = false, onClick = {}),
    ) {
      Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = if (bn) "ক্যাটাগরি" else "Categories",
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
          )
          TvRoundIconButton(onClick = onDismiss, testTag = "tv_categories_close") { tint ->
            Icon(Icons.Rounded.Close, contentDescription = "Close Categories", tint = tint)
          }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
          state = listState,
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f).fillMaxWidth().testTag("tv_categories_list"),
        ) {
          itemsIndexed(categories, key = { _, c -> c.name }) { idx, cat ->
            val selected = cat.name == activeCategory
            var focused by remember { mutableStateOf(false) }
            val title =
              when (cat.name) {
                "All" -> if (bn) "সব চ্যানেল" else "All Channels"
                "Favorites" -> if (bn) "পছন্দ" else "Favorites"
                else -> cat.name
              }
            Surface(
              shape = RoundedCornerShape(14.dp),
              color =
                when {
                  focused -> RrCrimson.copy(alpha = 0.34f)
                  selected -> RrCrimson.copy(alpha = 0.2f)
                  else -> Color.White.copy(alpha = 0.06f)
                },
              border =
                BorderStroke(
                  width = if (focused) 2.5.dp else 1.dp,
                  color = if (focused) RrGold else if (selected) RrCrimson else Color.White.copy(alpha = 0.12f),
                ),
              modifier =
                Modifier
                  .fillMaxWidth()
                  .heightIn(min = 52.dp)
                  .clip(RoundedCornerShape(14.dp))
                  .let { if (idx == activeIdx) it.focusRequester(activeFocus) else it }
                  .onFocusChanged { focused = it.isFocused }
                  .focusable()
                  .onKeyEvent { ev ->
                    if (isOkKey(ev)) {
                      onSelectCategory(cat.name)
                      true
                    } else {
                      false
                    }
                  }
                  .clickable { onSelectCategory(cat.name) }
                  .testTag("tv_category_${cat.name}"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = title,
                  style = MaterialTheme.typography.titleMedium,
                  color = Color.White,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                Surface(
                  shape = CircleShape,
                  color = if (focused) RrGold else Color.White.copy(alpha = 0.12f),
                ) {
                  Text(
                    text = "${cat.count}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (focused) Color.Black else Color.White,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TvChannelRow(
  index: Int,
  channel: ChannelItem,
  isActive: Boolean,
  isFav: Boolean,
  onSelect: () -> Unit,
  onToggleFavorite: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var focused by remember { mutableStateOf(false) }
  Surface(
    shape = RoundedCornerShape(14.dp),
    color =
      when {
        focused -> RrCrimson.copy(alpha = 0.36f)
        isActive -> RrCrimson.copy(alpha = 0.2f)
        else -> Color.White.copy(alpha = 0.05f)
      },
    border =
      BorderStroke(
        width = if (focused) 2.5.dp else 1.dp,
        color = if (focused) RrGold else if (isActive) RrCrimson else Color.White.copy(alpha = 0.1f),
      ),
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 60.dp)
        .clip(RoundedCornerShape(14.dp))
        .onFocusChanged { focused = it.isFocused }
        .focusable()
        .onKeyEvent { ev ->
          if (isOkKey(ev)) {
            onSelect()
            true
          } else {
            false
          }
        }
        .clickable(onClick = onSelect)
        .testTag("tv_channel_row_${channel.id}"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = index.toString().padStart(2, '0'),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = if (focused) RrGold else RrTextMuted,
      )
      ChannelLogoBox(
        logoUrl = channel.logo,
        channelName = channel.name,
        size = 40.dp,
        accent = if (focused) RrGold else RrCrimson,
        cornerRadius = 10.dp,
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = channel.name,
          style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = channel.group,
          style = MaterialTheme.typography.labelSmall,
          color = if (isActive) RrGold else RrTextMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (isActive) {
        Surface(color = RrCrimson, shape = CircleShape) {
          Text(
            text = "LIVE",
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
          )
        }
      }
      Box(
        modifier =
          Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onToggleFavorite)
            .testTag("tv_fav_${channel.id}"),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          contentDescription = "Favorite",
          tint = if (isFav) RrCrimson else RrTextMuted,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
private fun TvRoundIconButton(
  onClick: () -> Unit,
  testTag: String,
  modifier: Modifier = Modifier,
  icon: @Composable (Color) -> Unit,
) {
  var focused by remember { mutableStateOf(false) }
  Box(
    modifier =
      modifier
        .size(48.dp)
        .clip(CircleShape)
        .background(if (focused) RrGold else Color.White.copy(alpha = 0.12f))
        .onFocusChanged { focused = it.isFocused }
        .focusable()
        .onKeyEvent { ev ->
          if (isOkKey(ev)) {
            onClick()
            true
          } else {
            false
          }
        }
        .clickable(onClick = onClick)
        .testTag(testTag),
    contentAlignment = Alignment.Center,
  ) {
    icon(if (focused) Color.Black else Color.White)
  }
}
