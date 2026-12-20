package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.RrAmber
import com.example.ui.theme.RrCrimson
import com.example.ui.theme.RrDisplayFont
import com.example.ui.theme.RrGold
import com.example.ui.theme.RrObsidian
import com.example.ui.theme.RrTextMuted

@Composable
fun SplashScreenOverlay(
  isTvMode: Boolean,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "rrSplashAnim")
  val barSlide by transition.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec =
      infiniteRepeatable(
        animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
        repeatMode = RepeatMode.Reverse,
      ),
    label = "barSlide",
  )
  val livePulse by transition.animateFloat(
    initialValue = 0.45f,
    targetValue = 1f,
    animationSpec =
      infiniteRepeatable(
        animation = tween(durationMillis = 650, easing = LinearEasing),
        repeatMode = RepeatMode.Reverse,
      ),
    label = "livePulse",
  )

  val bgBrush = remember {
    Brush.verticalGradient(
      colors = listOf(Color(0xFF14070D), Color(0xFF070509), RrObsidian),
    )
  }
  val accentBrush = remember {
    Brush.horizontalGradient(
      colors = listOf(RrCrimson, RrGold, RrAmber),
    )
  }
  val trackColor = remember { Color.White.copy(alpha = 0.12f) }

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(bgBrush)
        .safeDrawingPadding()
        .focusable(false)
        .testTag("splash_screen_overlay"),
    contentAlignment = Alignment.Center,
  ) {
    val useWideLayout = isTvMode || maxWidth >= 560.dp

    Column(
      modifier = Modifier.padding(horizontal = 28.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      if (useWideLayout) {
        Image(
          painter = painterResource(id = R.drawable.tv_banner),
          contentDescription = stringResource(R.string.brand_icon_desc),
          contentScale = ContentScale.Crop,
          modifier =
            Modifier
              .width(240.dp)
              .height(135.dp)
              .clip(RoundedCornerShape(20.dp))
              .border(1.5.dp, RrGold.copy(alpha = 0.55f), RoundedCornerShape(20.dp)),
        )
      } else {
        Image(
          painter = painterResource(id = R.drawable.rr_logo),
          contentDescription = stringResource(R.string.brand_icon_desc),
          contentScale = ContentScale.Crop,
          modifier =
            Modifier
              .size(104.dp)
              .clip(RoundedCornerShape(24.dp))
              .border(1.5.dp, RrCrimson.copy(alpha = 0.7f), RoundedCornerShape(24.dp)),
        )
      }

      Spacer(modifier = Modifier.height(if (useWideLayout) 18.dp else 20.dp))

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = stringResource(R.string.app_name),
          fontFamily = RrDisplayFont,
          fontWeight = FontWeight.ExtraBold,
          fontSize = if (useWideLayout) 30.sp else 26.sp,
          letterSpacing = 2.5.sp,
          color = Color.White,
          textAlign = TextAlign.Center,
        )
        Surface(
          color = RrCrimson.copy(alpha = 0.22f),
          shape = RoundedCornerShape(50),
          border = BorderStroke(1.dp, RrCrimson.copy(alpha = 0.65f)),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Box(
              modifier =
                Modifier
                  .size(7.dp)
                  .alpha(livePulse)
                  .clip(CircleShape)
                  .background(RrCrimson),
            )
            Text(
              text = stringResource(R.string.splash_live_badge),
              style = MaterialTheme.typography.labelSmall,
              color = RrAmber,
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(if (useWideLayout) 22.dp else 24.dp))

      Box(
        modifier =
          Modifier
            .width(if (useWideLayout) 236.dp else 188.dp)
            .height(5.dp)
            .clip(CircleShape)
            .background(trackColor),
      ) {
        val fillFrac = 0.34f + (0.66f * barSlide)
        Box(
          modifier =
            Modifier
              .fillMaxWidth(fillFrac)
              .fillMaxHeight()
              .clip(CircleShape)
              .background(accentBrush),
        )
      }

      Spacer(modifier = Modifier.height(10.dp))

      Text(
        text = stringResource(R.string.splash_loading_channels),
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = if (useWideLayout) 14.sp else 13.sp),
        color = RrTextMuted,
        textAlign = TextAlign.Center,
      )
    }
  }
}
