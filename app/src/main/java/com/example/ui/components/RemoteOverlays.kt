package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.data.AdsConfig
import com.example.data.AppMode
import com.example.data.NoticeConfig
import com.example.ui.theme.RrAmber
import com.example.ui.theme.RrCrimson
import com.example.ui.theme.RrCrimsonDeep
import com.example.ui.theme.RrGlassBorder
import com.example.ui.theme.RrGold
import com.example.ui.theme.RrObsidian
import com.example.ui.theme.RrObsidianCard
import com.example.ui.theme.RrTextMuted

private fun isActivateKey(event: KeyEvent): Boolean =
  event.type == KeyEventType.KeyUp &&
    (event.key == Key.DirectionCenter ||
      event.key == Key.Enter ||
      event.key == Key.NumPadEnter)

@Composable
fun MaintenanceOverlay(
  message: String,
  onExitApp: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = true) { onExitApp() }

  val bg =
    Brush.radialGradient(
      colors = listOf(Color(0x66C92424), Color(0xFF12060B), RrObsidian),
      radius = 1000f,
    )

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(bg)
        .safeDrawingPadding()
        .padding(24.dp)
        .testTag("maintenance_overlay"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(26.dp),
      color = RrObsidianCard.copy(alpha = 0.94f),
      border = BorderStroke(1.5.dp, RrCrimson.copy(alpha = 0.65f)),
      shadowElevation = 20.dp,
      modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
    ) {
      Column(
        modifier =
          Modifier
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Box(
          modifier =
            Modifier
              .size(68.dp)
              .clip(RoundedCornerShape(20.dp))
              .background(RrCrimson.copy(alpha = 0.22f))
              .border(1.dp, RrCrimson.copy(alpha = 0.6f), RoundedCornerShape(20.dp)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            painter = painterResource(id = R.drawable.ic_build),
            contentDescription = stringResource(R.string.maintenance_badge),
            tint = RrGold,
            modifier = Modifier.size(34.dp),
          )
        }

        Surface(
          color = RrCrimson.copy(alpha = 0.2f),
          shape = CircleShape,
          border = BorderStroke(1.dp, RrCrimson.copy(alpha = 0.55f)),
        ) {
          Text(
            text = stringResource(R.string.maintenance_badge),
            style = MaterialTheme.typography.labelSmall,
            color = RrAmber,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
          )
        }

        Text(
          text = stringResource(R.string.maintenance_title),
          style = MaterialTheme.typography.headlineMedium,
          color = Color.White,
          textAlign = TextAlign.Center,
        )

        Text(
          text = message.ifBlank { stringResource(R.string.maintenance_default_msg) },
          style = MaterialTheme.typography.bodyLarge,
          color = RrTextMuted,
          textAlign = TextAlign.Center,
        )

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = RrGold,
          )
          Text(
            text = stringResource(R.string.maintenance_footer),
            style = MaterialTheme.typography.bodyMedium,
            color = RrGold.copy(alpha = 0.9f),
          )
        }
      }
    }
  }
}

@Composable
fun NoticeOverlay(
  notice: NoticeConfig,
  remainingSec: Int,
  onOpenLink: (String) -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = true) { onDismiss() }

  val primaryFocus = remember { FocusRequester() }
  LaunchedEffect(notice.effectiveId) {
    primaryFocus.requestFocus()
  }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.78f))
        .safeDrawingPadding()
        .padding(20.dp)
        .testTag("notice_overlay"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = RrObsidianCard.copy(alpha = 0.97f),
      border = BorderStroke(1.5.dp, RrGold.copy(alpha = 0.65f)),
      shadowElevation = 24.dp,
      modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
    ) {
      Column(
        modifier =
          Modifier
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
            Box(
              modifier =
                Modifier
                  .size(36.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(RrCrimson.copy(alpha = 0.24f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                painter = painterResource(id = R.drawable.ic_campaign),
                contentDescription = stringResource(R.string.notice_badge),
                tint = RrGold,
                modifier = Modifier.size(20.dp),
              )
            }
            Text(
              text = stringResource(R.string.notice_badge),
              style = MaterialTheme.typography.labelSmall,
              color = RrAmber,
            )
          }

          if (remainingSec > 0) {
            Surface(
              color = Color.White.copy(alpha = 0.1f),
              shape = CircleShape,
            ) {
              Text(
                text = "${remainingSec}s",
                style = MaterialTheme.typography.labelSmall,
                color = RrGold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              )
            }
          }
        }

        Text(
          text = notice.title.ifBlank { stringResource(R.string.notice_default_title) },
          style = MaterialTheme.typography.titleLarge,
          color = Color.White,
        )

        if (notice.text.isNotBlank()) {
          Text(
            text = notice.text,
            style = MaterialTheme.typography.bodyLarge,
            color = RrTextMuted,
          )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          val hasLink = notice.linkUrl.isNotBlank()
          if (hasLink) {
            var linkFocused by remember { mutableStateOf(false) }
            Button(
              onClick = { onOpenLink(notice.linkUrl) },
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = if (linkFocused) RrCrimson else RrCrimsonDeep,
                  contentColor = Color.White,
                ),
              border = if (linkFocused) BorderStroke(2.5.dp, RrGold) else null,
              shape = RoundedCornerShape(14.dp),
              modifier =
                Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .focusRequester(primaryFocus)
                  .onFocusChanged { linkFocused = it.isFocused }
                  .onKeyEvent { ev ->
                    if (isActivateKey(ev)) {
                      onOpenLink(notice.linkUrl)
                      true
                    } else {
                      false
                    }
                  }
                  .testTag("notice_link_button"),
            ) {
              Text(
                text = notice.buttonText.ifBlank { stringResource(R.string.notice_default_btn) },
                style = MaterialTheme.typography.labelLarge,
              )
              Spacer(modifier = Modifier.size(6.dp))
              Icon(
                painter = painterResource(id = R.drawable.ic_open_in_new),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
            }
          }

          var closeFocused by remember { mutableStateOf(false) }
          OutlinedButton(
            onClick = onDismiss,
            border =
              BorderStroke(
                width = if (closeFocused) 2.5.dp else 1.dp,
                color = if (closeFocused) RrGold else RrGlassBorder,
              ),
            shape = RoundedCornerShape(14.dp),
            modifier =
              Modifier
                .weight(if (hasLink) 0.8f else 1f)
                .heightIn(min = 48.dp)
                .let { if (!hasLink) it.focusRequester(primaryFocus) else it }
                .onFocusChanged { closeFocused = it.isFocused }
                .onKeyEvent { ev ->
                  if (isActivateKey(ev)) {
                    onDismiss()
                    true
                  } else {
                    false
                  }
                }
                .testTag("notice_close_button"),
          ) {
            Text(
              text = stringResource(R.string.btn_close),
              style = MaterialTheme.typography.labelLarge,
              color = if (closeFocused) RrGold else Color.White,
            )
          }
        }
      }
    }
  }
}

@Composable
fun PopupAdOverlay(
  ad: AdsConfig,
  remainingSec: Int,
  onOpenLink: (String) -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = true) { onDismiss() }

  val initialFocus = remember { FocusRequester() }
  val hasLink = ad.linkUrl.isNotBlank()
  LaunchedEffect(ad.effectiveId) {
    initialFocus.requestFocus()
  }

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.84f))
        .safeDrawingPadding()
        .padding(16.dp)
        .testTag("popup_ad_overlay"),
    contentAlignment = Alignment.Center,
  ) {
    val compactHeight = maxHeight < 560.dp
    val squareMaxSide =
      if (compactHeight) {
        (maxHeight * 0.48f).coerceIn(160.dp, 260.dp)
      } else {
        328.dp
      }

    Surface(
      shape = RoundedCornerShape(24.dp),
      color = RrObsidianCard.copy(alpha = 0.98f),
      border = BorderStroke(1.5.dp, RrCrimson.copy(alpha = 0.72f)),
      shadowElevation = 24.dp,
      modifier = Modifier.widthIn(max = 390.dp).fillMaxWidth(),
    ) {
      Column(
        modifier =
          Modifier
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Surface(
            color = RrGold.copy(alpha = 0.16f),
            shape = CircleShape,
            border = BorderStroke(1.dp, RrGold.copy(alpha = 0.55f)),
          ) {
            Text(
              text = stringResource(R.string.ad_badge),
              style = MaterialTheme.typography.labelSmall,
              color = RrGold,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (remainingSec > 0) {
              Surface(
                color = Color.White.copy(alpha = 0.12f),
                shape = CircleShape,
              ) {
                Text(
                  text = stringResource(R.string.btn_skip_in, remainingSec),
                  style = MaterialTheme.typography.labelSmall,
                  color = RrAmber,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
              }
            }

            var xFocused by remember { mutableStateOf(false) }
            Box(
              modifier =
                Modifier
                  .size(48.dp)
                  .clip(CircleShape)
                  .background(if (xFocused) RrGold else Color.White.copy(alpha = 0.12f))
                  .border(
                    width = if (xFocused) 2.5.dp else 1.dp,
                    color = if (xFocused) Color.White else RrGlassBorder,
                    shape = CircleShape,
                  )
                  .onFocusChanged { xFocused = it.isFocused }
                  .focusable()
                  .onKeyEvent { ev ->
                    if (isActivateKey(ev)) {
                      onDismiss()
                      true
                    } else {
                      false
                    }
                  }
                  .clickable(onClick = onDismiss)
                  .testTag("ad_close_icon_button"),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.btn_close),
                tint = if (xFocused) Color.Black else Color.White,
                modifier = Modifier.size(22.dp),
              )
            }
          }
        }

        // Strict 1:1 square aspect-ratio popup banner matching Admin Panel preview
        var mediaFocused by remember { mutableStateOf(false) }
        Box(
          modifier =
            Modifier
              .widthIn(max = squareMaxSide)
              .fillMaxWidth()
              .aspectRatio(1f)
              .clip(RoundedCornerShape(18.dp))
              .background(
                Brush.linearGradient(
                  colors = listOf(Color(0xFF280811), Color(0xFF10060B), Color(0xFF1E0B1A)),
                ),
              )
              .border(
                width = if (mediaFocused) 2.5.dp else 1.dp,
                color = if (mediaFocused) RrGold else RrGlassBorder.copy(alpha = 0.4f),
                shape = RoundedCornerShape(18.dp),
              )
              .let { base ->
                if (hasLink) {
                  base
                    .onFocusChanged { mediaFocused = it.isFocused }
                    .focusable()
                    .onKeyEvent { ev ->
                      if (isActivateKey(ev)) {
                        onOpenLink(ad.linkUrl)
                        true
                      } else {
                        false
                      }
                    }
                    .clickable { onOpenLink(ad.linkUrl) }
                } else {
                  base
                }
              },
          contentAlignment = Alignment.Center,
        ) {
          if (ad.imageUrl.isNotBlank()) {
            SubcomposeAsyncImage(
              model = ad.imageUrl,
              contentDescription = stringResource(R.string.ad_image_desc),
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize(),
              loading = {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                  CircularProgressIndicator(color = RrCrimson, strokeWidth = 2.5.dp)
                }
              },
              error = {
                AdTextFallbackSquare(ad = ad)
              },
            )
          } else {
            AdTextFallbackSquare(ad = ad)
          }
        }

        if (ad.note.isNotBlank() && ad.imageUrl.isNotBlank()) {
          Text(
            text = ad.note,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.94f),
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (hasLink) {
            var visitFocused by remember { mutableStateOf(false) }
            Button(
              onClick = { onOpenLink(ad.linkUrl) },
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = if (visitFocused) RrCrimson else RrCrimsonDeep,
                  contentColor = Color.White,
                ),
              border = if (visitFocused) BorderStroke(2.5.dp, RrGold) else null,
              shape = RoundedCornerShape(14.dp),
              modifier =
                Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .focusRequester(initialFocus)
                  .onFocusChanged { visitFocused = it.isFocused }
                  .onKeyEvent { ev ->
                    if (isActivateKey(ev)) {
                      onOpenLink(ad.linkUrl)
                      true
                    } else {
                      false
                    }
                  }
                  .testTag("ad_link_button"),
            ) {
              Text(
                text = stringResource(R.string.ad_open_link),
                style = MaterialTheme.typography.labelLarge,
              )
              Spacer(modifier = Modifier.size(6.dp))
              Icon(
                painter = painterResource(id = R.drawable.ic_open_in_new),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
            }
          }

          var closeFocused by remember { mutableStateOf(false) }
          OutlinedButton(
            onClick = onDismiss,
            border =
              BorderStroke(
                width = if (closeFocused) 2.5.dp else 1.dp,
                color = if (closeFocused) RrGold else RrGlassBorder,
              ),
            shape = RoundedCornerShape(14.dp),
            modifier =
              Modifier
                .weight(if (hasLink) 0.85f else 1f)
                .heightIn(min = 48.dp)
                .let { if (!hasLink) it.focusRequester(initialFocus) else it }
                .onFocusChanged { closeFocused = it.isFocused }
                .onKeyEvent { ev ->
                  if (isActivateKey(ev)) {
                    onDismiss()
                    true
                  } else {
                    false
                  }
                }
                .testTag("ad_close_button"),
          ) {
            Text(
              text = stringResource(R.string.btn_close),
              style = MaterialTheme.typography.labelLarge,
              color = if (closeFocused) RrGold else Color.White,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun AdTextFallbackSquare(ad: AdsConfig) {
  Column(
    modifier = Modifier.fillMaxSize().padding(18.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Image(
      painter = painterResource(id = R.drawable.rr_logo),
      contentDescription = stringResource(R.string.brand_icon_desc),
      contentScale = ContentScale.Crop,
      modifier = Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)),
    )
    if (ad.note.isNotBlank()) {
      Spacer(modifier = Modifier.height(14.dp))
      Text(
        text = ad.note,
        style = MaterialTheme.typography.titleMedium,
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
      )
    }
    if (ad.linkUrl.isNotBlank()) {
      Spacer(modifier = Modifier.height(10.dp))
      Text(
        text = ad.linkUrl,
        style = MaterialTheme.typography.labelSmall,
        color = RrAmber,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun ModeSwitchDialog(
  currentMode: AppMode?,
  onSelectMode: (AppMode) -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = true) { onDismiss() }

  val mobileFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) {
    mobileFocus.requestFocus()
  }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.78f))
        .safeDrawingPadding()
        .padding(24.dp)
        .clickable(onClick = onDismiss)
        .testTag("mode_switch_dialog"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = RrObsidianCard.copy(alpha = 0.98f),
      border = BorderStroke(1.5.dp, RrCrimson.copy(alpha = 0.65f)),
      shadowElevation = 24.dp,
      modifier =
        Modifier
          .widthIn(max = 420.dp)
          .fillMaxWidth()
          .clickable(enabled = false, onClick = {}),
    ) {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = stringResource(R.string.mode_switch_dialog_title),
          style = MaterialTheme.typography.titleLarge,
          color = Color.White,
        )
        Text(
          text = stringResource(R.string.mode_switch_dialog_subtitle),
          style = MaterialTheme.typography.bodyMedium,
          color = RrTextMuted,
        )

        ModeSwitchRowButton(
          title = stringResource(R.string.mode_mobile_title),
          subtitle = stringResource(R.string.mode_mobile_tag),
          isActive = currentMode == AppMode.MOBILE,
          icon = {
            Icon(
              painter = painterResource(id = R.drawable.ic_smartphone),
              contentDescription = null,
              tint = RrCrimson,
              modifier = Modifier.size(24.dp),
            )
          },
          onClick = { onSelectMode(AppMode.MOBILE) },
          modifier =
            Modifier
              .focusRequester(mobileFocus)
              .testTag("switch_to_mobile_button"),
        )

        ModeSwitchRowButton(
          title = stringResource(R.string.mode_tv_title),
          subtitle = stringResource(R.string.mode_tv_tag),
          isActive = currentMode == AppMode.TV,
          icon = {
            Icon(
              painter = painterResource(id = R.drawable.ic_tv),
              contentDescription = null,
              tint = RrGold,
              modifier = Modifier.size(24.dp),
            )
          },
          onClick = { onSelectMode(AppMode.TV) },
          modifier = Modifier.testTag("switch_to_tv_button"),
        )

        var cancelFocused by remember { mutableStateOf(false) }
        OutlinedButton(
          onClick = onDismiss,
          border =
            BorderStroke(
              width = if (cancelFocused) 2.5.dp else 1.dp,
              color = if (cancelFocused) RrGold else RrGlassBorder,
            ),
          shape = RoundedCornerShape(14.dp),
          modifier =
            Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .onFocusChanged { cancelFocused = it.isFocused }
              .onKeyEvent { ev ->
                if (isActivateKey(ev)) {
                  onDismiss()
                  true
                } else {
                  false
                }
              }
              .testTag("switch_mode_cancel_button"),
        ) {
          Text(
            text = stringResource(R.string.btn_cancel),
            style = MaterialTheme.typography.labelLarge,
            color = if (cancelFocused) RrGold else Color.White,
          )
        }
      }
    }
  }
}

@Composable
private fun ModeSwitchRowButton(
  title: String,
  subtitle: String,
  isActive: Boolean,
  icon: @Composable () -> Unit,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var focused by remember { mutableStateOf(false) }
  Surface(
    shape = RoundedCornerShape(16.dp),
    color =
      when {
        focused -> RrCrimson.copy(alpha = 0.28f)
        isActive -> Color.White.copy(alpha = 0.1f)
        else -> Color.White.copy(alpha = 0.05f)
      },
    border =
      BorderStroke(
        width = if (focused) 2.5.dp else 1.dp,
        color = if (focused) RrGold else if (isActive) RrCrimson else RrGlassBorder.copy(alpha = 0.3f),
      ),
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 64.dp)
        .clip(RoundedCornerShape(16.dp))
        .onFocusChanged { focused = it.isFocused }
        .focusable()
        .onKeyEvent { event ->
          if (isActivateKey(event)) {
            onClick()
            true
          } else {
            false
          }
        }
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      icon()
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
          color = RrTextMuted,
        )
      }
      if (isActive) {
        Surface(
          color = RrCrimson.copy(alpha = 0.25f),
          shape = CircleShape,
          border = BorderStroke(1.dp, RrCrimson.copy(alpha = 0.7f)),
        ) {
          Text(
            text = stringResource(R.string.mode_current_badge),
            style = MaterialTheme.typography.labelSmall,
            color = RrAmber,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
      }
    }
  }
}
