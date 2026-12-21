package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal data class TvNativeInputRequest(
  val kind: String,
  val initialText: String,
  val placeholder: String,
)

@Composable
internal fun TvNativeInputBar(
  request: TvNativeInputRequest,
  onLiveTextChanged: (kind: String, text: String) -> Unit,
  onSubmit: (kind: String, text: String) -> Unit,
  onDismiss: () -> Unit,
) {
  val isM3u = request.kind == "m3u"
  val gold = Color(0xFFFACC15)
  val cardBg = Color(0xFF0B101D)
  val fieldBg = Color(0xFF131A2B)
  val focusRequester = remember(request) { FocusRequester() }
  val keyboardController = LocalSoftwareKeyboardController.current

  var fieldValue by remember(request) {
    mutableStateOf(
      TextFieldValue(
        text = request.initialText,
        selection = TextRange(request.initialText.length),
      ),
    )
  }

  BackHandler(enabled = true) {
    keyboardController?.hide()
    onDismiss()
  }

  LaunchedEffect(request) {
    delay(40L)
    runCatching { focusRequester.requestFocus() }
    keyboardController?.show()
    delay(120L)
    runCatching { focusRequester.requestFocus() }
    keyboardController?.show()
  }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(Color(0x99020409))
        .clickable {
          keyboardController?.hide()
          onDismiss()
        }
        .statusBarsPadding()
        .padding(horizontal = 18.dp, vertical = 14.dp),
    contentAlignment = Alignment.TopCenter,
  ) {
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = cardBg,
      border = BorderStroke(2.dp, gold),
      shadowElevation = 10.dp,
      modifier =
        Modifier.fillMaxWidth()
          .widthIn(max = 680.dp)
          .clickable(enabled = false) {}
          .testTag("tv_native_input_card"),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = if (isM3u) Icons.Rounded.Edit else Icons.Rounded.Search,
            contentDescription = null,
            tint = gold,
            modifier = Modifier.size(20.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = if (isM3u) "Custom M3U Playlist Link" else "Search Channel",
            color = gold,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.weight(1f),
          )
          IconButton(
            onClick = {
              keyboardController?.hide()
              onDismiss()
            },
            modifier = Modifier.testTag("tv_native_input_close"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = "Close",
              tint = Color.White,
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedTextField(
            value = fieldValue,
            onValueChange = { next ->
              fieldValue = next
              onLiveTextChanged(request.kind, next.text)
            },
            singleLine = true,
            placeholder = {
              Text(
                text = request.placeholder,
                color = Color(0x99FFFFFF),
                fontSize = 15.sp,
              )
            },
            textStyle = TextStyle(
              color = Color.White,
              fontSize = 16.sp,
              fontWeight = FontWeight.SemiBold,
            ),
            trailingIcon = {
              if (fieldValue.text.isNotEmpty()) {
                IconButton(
                  onClick = {
                    fieldValue = TextFieldValue("")
                    onLiveTextChanged(request.kind, "")
                  },
                  modifier = Modifier.testTag("tv_native_input_clear"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear",
                    tint = Color(0xFFCBD5E1),
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            },
            keyboardOptions =
              KeyboardOptions(
                keyboardType = if (isM3u) KeyboardType.Uri else KeyboardType.Text,
                imeAction = if (isM3u) ImeAction.Done else ImeAction.Search,
                autoCorrectEnabled = false,
              ),
            keyboardActions =
              KeyboardActions(
                onSearch = {
                  keyboardController?.hide()
                  onSubmit(request.kind, fieldValue.text)
                },
                onDone = {
                  keyboardController?.hide()
                  onSubmit(request.kind, fieldValue.text)
                },
              ),
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = fieldBg,
                unfocusedContainerColor = fieldBg,
                cursorColor = gold,
                focusedBorderColor = gold,
                unfocusedBorderColor = Color(0x88FACC15),
              ),
            shape = RoundedCornerShape(12.dp),
            modifier =
              Modifier.weight(1f)
                .focusRequester(focusRequester)
                .testTag("tv_native_input_field"),
          )

          Button(
            onClick = {
              keyboardController?.hide()
              onSubmit(request.kind, fieldValue.text)
            },
            colors =
              ButtonDefaults.buttonColors(
                containerColor = gold,
                contentColor = Color(0xFF140E00),
              ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.testTag("tv_native_input_submit"),
          ) {
            Icon(
              imageVector = if (isM3u) Icons.Rounded.Check else Icons.Rounded.Search,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = if (isM3u) "Save" else "OK",
              fontWeight = FontWeight.Black,
              fontSize = 14.sp,
            )
          }
        }
      }
    }
  }
}
