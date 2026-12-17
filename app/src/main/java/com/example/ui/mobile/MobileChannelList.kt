package com.example.ui.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppLanguage
import com.example.data.CategoryItem
import com.example.data.ChannelItem
import com.example.ui.RrUiState
import com.example.ui.components.ChannelLogoBox
import com.example.ui.theme.RrGlassBorder
import com.example.ui.theme.RrTextMuted

@Composable
fun MobileHomeTab(
  state: RrUiState,
  showSearchBar: Boolean,
  showRecentsOnly: Boolean,
  onToggleRecentsOnly: () -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onToggleGridView: () -> Unit,
  onSelectCategory: (String) -> Unit,
  onSelectChannel: (ChannelItem) -> Unit,
  onToggleFavorite: (ChannelItem) -> Unit,
  onRetryPlaylist: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val bn = state.language == AppLanguage.BN
  val accent = state.activeTheme.accent

  val displayedChannels =
    remember(
      state.channels,
      state.activeCategory,
      state.searchQuery,
      state.favoriteKeys,
      state.recentKeys,
      showRecentsOnly,
    ) {
      val q = state.searchQuery.trim()
      val base =
        if (showRecentsOnly) {
          val mapByNorm = state.channels.associateBy { it.normKey }
          state.recentKeys.mapNotNull { mapByNorm[it] }
        } else {
          when (state.activeCategory) {
            "All" -> state.channels
            "Favorites" -> state.channels.filter { state.favoriteKeys.contains(it.normKey) }
            else -> state.channels.filter { it.group.equals(state.activeCategory, ignoreCase = true) }
          }
        }
      if (q.isEmpty()) base
      else base.filter {
        it.name.contains(q, ignoreCase = true) || it.group.contains(q, ignoreCase = true)
      }
    }

  Column(modifier = modifier.fillMaxSize()) {
    if (showSearchBar) {
      OutlinedTextField(
        value = state.searchQuery,
        onValueChange = onSearchQueryChange,
        singleLine = true,
        placeholder = {
          Text(
            if (bn) "চ্যানেল খুঁজুন..." else "Search channels...",
            color = RrTextMuted,
          )
        },
        leadingIcon = {
          Icon(Icons.Rounded.Search, contentDescription = null, tint = accent)
        },
        trailingIcon = {
          if (state.searchQuery.isNotEmpty()) {
            IconButton(onClick = { onSearchQueryChange("") }) {
              Icon(Icons.Rounded.Clear, contentDescription = "Clear search", tint = RrTextMuted)
            }
          }
        },
        shape = RoundedCornerShape(14.dp),
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = accent,
            unfocusedBorderColor = RrGlassBorder.copy(alpha = 0.4f),
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = accent,
          ),
        modifier =
          Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("mobile_search_input"),
      )
    }

    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        MobileFilterChip(
          label = if (bn) "সব (${state.channels.size})" else "All (${state.channels.size})",
          selected = !showRecentsOnly && state.activeCategory == "All",
          accent = accent,
          onClick = {
            if (showRecentsOnly) onToggleRecentsOnly()
            onSelectCategory("All")
          },
          testTag = "chip_all_channels",
        )
        MobileFilterChip(
          label = if (bn) "রিসেন্ট" else "Recent",
          selected = showRecentsOnly,
          accent = accent,
          onClick = onToggleRecentsOnly,
          testTag = "chip_recent_channels",
        )
        state.categories
          .filter { it.name != "All" }
          .take(18)
          .forEach { cat ->
            val catLabel =
              if (cat.name == "Favorites") {
                if (bn) "পছন্দ (${cat.count})" else "Favs (${cat.count})"
              } else {
                "${cat.name} (${cat.count})"
              }
            MobileFilterChip(
              label = catLabel,
              selected = !showRecentsOnly && state.activeCategory == cat.name,
              accent = accent,
              onClick = {
                if (showRecentsOnly) onToggleRecentsOnly()
                onSelectCategory(cat.name)
              },
              testTag = "chip_cat_${cat.name}",
            )
          }
      }

      IconButton(
        onClick = onToggleGridView,
        modifier = Modifier.testTag("mobile_grid_list_toggle"),
      ) {
        if (state.isGridView) {
          Icon(Icons.Rounded.List, contentDescription = "Switch to List view", tint = Color.White)
        } else {
          Icon(
            painter = painterResource(id = R.drawable.ic_grid_view),
            contentDescription = "Switch to Grid view",
            tint = Color.White,
            modifier = Modifier.size(22.dp),
          )
        }
      }
    }

    when {
      state.isLoadingPlaylist && state.channels.isEmpty() -> {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(color = accent)
            Text(
              text = if (bn) "চ্যানেল লোড হচ্ছে..." else "Loading live channels...",
              color = RrTextMuted,
            )
          }
        }
      }
      displayedChannels.isEmpty() -> {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
          Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              text =
                state.playlistError
                  ?: if (bn) "কোনো চ্যানেল পাওয়া যায়নি" else "No channels matched",
              color = RrTextMuted,
              textAlign = TextAlign.Center,
            )
            OutlinedButton(
              onClick = onRetryPlaylist,
              border = BorderStroke(1.dp, accent),
              modifier = Modifier.heightIn(min = 48.dp).testTag("mobile_retry_playlist"),
            ) {
              Icon(Icons.Rounded.Refresh, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (bn) "রিফ্রেশ" else "Refresh", color = Color.White)
            }
          }
        }
      }
      state.isGridView -> {
        LazyVerticalGrid(
          columns = GridCells.Adaptive(minSize = 104.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxSize().testTag("mobile_channels_grid"),
        ) {
          items(displayedChannels, key = { it.id }) { channel ->
            val isActive = state.currentChannel?.id == channel.id
            val isFav = state.favoriteKeys.contains(channel.normKey)
            MobileChannelGridCard(
              channel = channel,
              isActive = isActive,
              isFav = isFav,
              accent = accent,
              onClick = { onSelectChannel(channel) },
              onToggleFavorite = { onToggleFavorite(channel) },
            )
          }
        }
      }
      else -> {
        LazyColumn(
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxSize().testTag("mobile_channels_list"),
        ) {
          items(displayedChannels, key = { it.id }) { channel ->
            val isActive = state.currentChannel?.id == channel.id
            val isFav = state.favoriteKeys.contains(channel.normKey)
            MobileChannelRowCard(
              channel = channel,
              isActive = isActive,
              isFav = isFav,
              accent = accent,
              onClick = { onSelectChannel(channel) },
              onToggleFavorite = { onToggleFavorite(channel) },
            )
          }
        }
      }
    }
  }
}

@Composable
fun MobileCategoriesTab(
  categories: List<CategoryItem>,
  activeCategory: String,
  language: AppLanguage,
  accent: Color,
  onSelectCategory: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val bn = language == AppLanguage.BN
  LazyVerticalGrid(
    columns = GridCells.Adaptive(minSize = 152.dp),
    contentPadding = PaddingValues(14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    modifier = modifier.fillMaxSize().testTag("mobile_categories_grid"),
  ) {
    items(categories, key = { it.name }) { cat ->
      val selected = cat.name == activeCategory
      val title =
        when (cat.name) {
          "All" -> if (bn) "সব চ্যানেল" else "All Channels"
          "Favorites" -> if (bn) "পছন্দের তালিকা" else "Favorites"
          else -> cat.name
        }
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) accent else Color.White.copy(alpha = 0.1f)),
        modifier =
          Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onSelectCategory(cat.name) }
            .testTag("mobile_cat_card_${cat.name}"),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "${cat.count} ${if (bn) "টি চ্যানেল" else "Channels"}",
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) accent else RrTextMuted,
          )
        }
      }
    }
  }
}

@Composable
private fun MobileChannelGridCard(
  channel: ChannelItem,
  isActive: Boolean,
  isFav: Boolean,
  accent: Color,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = if (isActive) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f),
    border =
      BorderStroke(
        width = if (isActive) 1.5.dp else 1.dp,
        color = if (isActive) accent else Color.White.copy(alpha = 0.09f),
      ),
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 112.dp)
        .clip(RoundedCornerShape(14.dp))
        .clickable(onClick = onClick)
        .testTag("mobile_channel_card_${channel.id}"),
  ) {
    Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        ChannelLogoBox(
          logoUrl = channel.logo,
          channelName = channel.name,
          size = 48.dp,
          accent = accent,
          cornerRadius = 12.dp,
        )
        Text(
          text = channel.name,
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp),
          color = Color.White,
          textAlign = TextAlign.Center,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (isActive) {
        Box(
          modifier =
            Modifier
              .align(Alignment.TopStart)
              .clip(CircleShape)
              .background(accent)
              .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
          Text("LIVE", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
      }

      if (isFav) {
        Icon(
          imageVector = Icons.Rounded.Favorite,
          contentDescription = "Favorite",
          tint = accent,
          modifier =
            Modifier
              .align(Alignment.TopEnd)
              .minimumInteractiveComponentSize()
              .size(16.dp)
              .clickable(onClick = onToggleFavorite),
        )
      }
    }
  }
}

@Composable
private fun MobileChannelRowCard(
  channel: ChannelItem,
  isActive: Boolean,
  isFav: Boolean,
  accent: Color,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = if (isActive) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f),
    border =
      BorderStroke(
        width = if (isActive) 1.5.dp else 1.dp,
        color = if (isActive) accent else Color.White.copy(alpha = 0.09f),
      ),
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 64.dp)
        .clip(RoundedCornerShape(14.dp))
        .clickable(onClick = onClick)
        .testTag("mobile_channel_row_${channel.id}"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      ChannelLogoBox(
        logoUrl = channel.logo,
        channelName = channel.name,
        size = 44.dp,
        accent = accent,
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = channel.name,
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = channel.group,
          style = MaterialTheme.typography.labelSmall,
          color = if (isActive) accent else RrTextMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (isActive) {
        Surface(color = accent, shape = CircleShape) {
          Text(
            text = "LIVE",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }
      }
      IconButton(onClick = onToggleFavorite) {
        Icon(
          imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          contentDescription = "Favorite",
          tint = if (isFav) accent else RrTextMuted,
        )
      }
    }
  }
}

@Composable
private fun MobileFilterChip(
  label: String,
  selected: Boolean,
  accent: Color,
  onClick: () -> Unit,
  testTag: String,
) {
  Box(
    modifier =
      Modifier
        .minimumInteractiveComponentSize()
        .heightIn(min = 38.dp)
        .clip(CircleShape)
        .background(if (selected) accent else Color.White.copy(alpha = 0.08f))
        .border(
          width = 1.dp,
          color = if (selected) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.1f),
          shape = CircleShape,
        )
        .clickable(onClick = onClick)
        .padding(horizontal = 13.dp, vertical = 8.dp)
        .testTag(testTag),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = Color.White,
      maxLines = 1,
    )
  }
}
