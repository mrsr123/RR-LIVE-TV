package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppMode
import com.example.ui.theme.RrAmber
import com.example.ui.theme.RrCrimson
import com.example.ui.theme.RrCrimsonDeep
import com.example.ui.theme.RrDisplayFont
import com.example.ui.theme.RrGlassBorder
import com.example.ui.theme.RrGold
import com.example.ui.theme.RrObsidian
import com.example.ui.theme.RrObsidianCard
import com.example.ui.theme.RrTextMuted

@Composable
fun ModeSelectorScreen(
  onSelectMode: (AppMode) -> Unit,
  modifier: Modifier = Modifier,
) {
  val mobileFocusRequester = remember { FocusRequester() }

  LaunchedEffect(Unit) {
    withFrameNanos {}
    runCatching { mobileFocusRequester.requestFocus() }
  }

  val backgroundBrush = remember {
    Brush.verticalGradient(
      colors = listOf(Color(0xFF1A070D), Color(0xFF0B0508), RrObsidian),
    )
  }

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(backgroundBrush)
        .safeDrawingPadding(),
  ) {
    val isWide = maxWidth >= 560.dp

    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(
            horizontal = if (isWide) 48.dp else 20.dp,
            vertical = if (isWide) 36.dp else 16.dp,
          )
          .verticalScroll(rememberScrollState()),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isWide) 12.dp else 14.dp),
      ) {
        Image(
          painter = painterResource(id = R.drawable.rr_logo),
          contentDescription = stringResource(R.string.brand_icon_desc),
          contentScale = ContentScale.Crop,
          modifier =
            Modifier
              .size(if (isWide) 48.dp else 54.dp)
              .clip(RoundedCornerShape(14.dp))
              .border(1.5.dp, RrCrimson.copy(alpha = 0.7f), RoundedCornerShape(14.dp)),
        )
        Column {
          Surface(
            color = RrCrimson.copy(alpha = 0.18f),
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, RrCrimson.copy(alpha = 0.5f)),
          ) {
            Text(
              text = stringResource(R.string.mode_selector_badge),
              style = MaterialTheme.typography.labelSmall,
              color = RrAmber,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            )
          }
          Spacer(modifier = Modifier.height(3.dp))
          Text(
            text = stringResource(R.string.app_name),
            fontFamily = RrDisplayFont,
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (isWide) 24.sp else 24.sp,
            letterSpacing = 2.sp,
            color = Color.White,
          )
        }
      }

      Spacer(modifier = Modifier.height(if (isWide) 10.dp else 16.dp))

      Text(
        text = stringResource(R.string.mode_selector_title),
        style =
          if (isWide) MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
          else MaterialTheme.typography.headlineMedium,
        color = Color.White,
        textAlign = TextAlign.Center,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = stringResource(R.string.mode_selector_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = RrTextMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 540.dp),
      )

      Spacer(modifier = Modifier.height(if (isWide) 14.dp else 24.dp))

      if (isWide) {
        Row(
          modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(18.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          ModeOptionCard(
            title = stringResource(R.string.mode_mobile_title),
            subtitle = stringResource(R.string.mode_mobile_subtitle),
            badge = stringResource(R.string.mode_mobile_tag),
            icon = painterResource(id = R.drawable.ic_smartphone),
            accentColor = RrCrimson,
            onClick = { onSelectMode(AppMode.MOBILE) },
            modifier =
              Modifier
                .weight(1f)
                .focusRequester(mobileFocusRequester)
                .testTag("mode_mobile_card"),
          )
          ModeOptionCard(
            title = stringResource(R.string.mode_tv_title),
            subtitle = stringResource(R.string.mode_tv_subtitle),
            badge = stringResource(R.string.mode_tv_tag),
            icon = painterResource(id = R.drawable.ic_tv),
            accentColor = RrGold,
            onClick = { onSelectMode(AppMode.TV) },
            modifier = Modifier.weight(1f).testTag("mode_tv_card"),
          )
        }
      } else {
        Column(
          modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          ModeOptionCard(
            title = stringResource(R.string.mode_mobile_title),
            subtitle = stringResource(R.string.mode_mobile_subtitle),
            badge = stringResource(R.string.mode_mobile_tag),
            icon = painterResource(id = R.drawable.ic_smartphone),
            accentColor = RrCrimson,
            onClick = { onSelectMode(AppMode.MOBILE) },
            modifier =
              Modifier
                .fillMaxWidth()
                .focusRequester(mobileFocusRequester)
                .testTag("mode_mobile_card"),
          )
          ModeOptionCard(
            title = stringResource(R.string.mode_tv_title),
            subtitle = stringResource(R.string.mode_tv_subtitle),
            badge = stringResource(R.string.mode_tv_tag),
            icon = painterResource(id = R.drawable.ic_tv),
            accentColor = RrGold,
            onClick = { onSelectMode(AppMode.TV) },
            modifier = Modifier.fillMaxWidth().testTag("mode_tv_card"),
          )
        }
      }

      Spacer(modifier = Modifier.height(if (isWide) 12.dp else 20.dp))

      Text(
        text = stringResource(R.string.mode_switch_hint),
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
        color = RrTextMuted.copy(alpha = 0.8f),
        textAlign = TextAlign.Center,
      )
    }
  }
}

@Composable
private fun ModeOptionCard(
  title: String,
  subtitle: String,
  badge: String,
  icon: Painter,
  accentColor: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var isFocused by remember { mutableStateOf(false) }
  val scale by animateFloatAsState(targetValue = if (isFocused) 1.025f else 1f, label = "cardScale")

  val borderColor = if (isFocused) RrGold else RrGlassBorder.copy(alpha = 0.35f)
  val borderWidth = if (isFocused) 2.5.dp else 1.dp

  val cardBrush = remember(isFocused, accentColor) {
    Brush.linearGradient(
      colors =
        if (isFocused) {
          listOf(accentColor.copy(alpha = 0.34f), RrCrimsonDeep.copy(alpha = 0.28f), RrObsidianCard)
        } else {
          listOf(accentColor.copy(alpha = 0.16f), RrObsidianCard, Color(0xFF0A060A))
        },
    )
  }

  Surface(
    shape = RoundedCornerShape(22.dp),
    color = Color.Transparent,
    border = BorderStroke(borderWidth, borderColor),
    shadowElevation = 0.dp,
    modifier =
      modifier
        .scale(scale)
        .clip(RoundedCornerShape(22.dp))
        .background(cardBrush)
        .onFocusChanged { isFocused = it.isFocused }
        .focusable()
        .onKeyEvent { event ->
          if (
            event.type == KeyEventType.KeyUp &&
              (event.key == Key.DirectionCenter ||
                event.key == Key.Enter ||
                event.key == Key.NumPadEnter)
          ) {
            onClick()
            true
          } else {
            false
          }
        }
        .clickable(onClick = onClick),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Box(
          modifier =
            Modifier
              .size(48.dp)
              .clip(RoundedCornerShape(14.dp))
              .background(accentColor.copy(alpha = 0.22f))
              .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            painter = icon,
            contentDescription = title,
            tint = accentColor,
            modifier = Modifier.size(26.dp),
          )
        }

        Surface(
          color = Color.White.copy(alpha = 0.08f),
          shape = CircleShape,
          border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        ) {
          Text(
            text = badge,
            style = MaterialTheme.typography.labelSmall,
            color = if (isFocused) RrGold else Color.White.copy(alpha = 0.85f),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
          )
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleLarge,
          color = Color.White,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = RrTextMuted,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
      ) {
        Box(
          modifier =
            Modifier
              .size(48.dp)
              .clip(CircleShape)
              .background(if (isFocused) RrGold else accentColor.copy(alpha = 0.22f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
            contentDescription = title,
            tint = if (isFocused) Color.Black else Color.White,
            modifier = Modifier.size(22.dp),
          )
        }
      }
    }
  }
}
