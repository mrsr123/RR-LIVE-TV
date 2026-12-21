package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Invisible native Android [EditText] proxy used exclusively in TV mode.
 *
 * Older Android 7-11 TV WebViews often open the soft keyboard against a dead or disconnected
 * `InputConnection` when focusing HTML `<input>` elements via D-pad remote, so typed letters never
 * appear. Routing IME input through a real native [EditText] (with `IME_FLAG_NO_EXTRACT_UI`) and
 * mirroring every character live into the original inline HTML `#q` / `#uin` boxes keeps the exact
 * inline TV UI while making typing work reliably on all Android TV boxes and keyboards.
 */
@SuppressLint("AppCompatCustomView")
class TvInlineInputProxy(
  context: Context,
  private val onLiveText: (kind: String, text: String, submit: Boolean, closed: Boolean) -> Unit,
  private val onActiveChanged: (Boolean) -> Unit,
  private val onReturnFocusToWebView: () -> Unit,
) {
  private var active = false
  private var currentKind = "search"
  private var suppressWatcher = false
  private var released = false
  private var sessionSeq = 0

  val editText: EditText =
    object : EditText(context) {
      override fun onKeyPreIme(keyCode: Int, event: KeyEvent?): Boolean {
        if (active && keyCode == KeyEvent.KEYCODE_BACK && event != null) {
          if (event.action == KeyEvent.ACTION_DOWN) return true
          if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
            close(submit = false, notifyJs = true)
            return true
          }
        }
        return super.onKeyPreIme(keyCode, event)
      }
    }.apply {
      layoutParams =
        FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.START)
      setBackgroundColor(AndroidColor.TRANSPARENT)
      setTextColor(AndroidColor.TRANSPARENT)
      setHintTextColor(AndroidColor.TRANSPARENT)
      setPadding(0, 0, 0, 0)
      alpha = 0f
      isCursorVisible = false
      isSingleLine = true
      maxLines = 1
      isFocusable = true
      isFocusableInTouchMode = true
      visibility = View.GONE
      importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }

  private val textWatcher =
    object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
      override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
      override fun afterTextChanged(s: Editable?) {
        if (released || !active || suppressWatcher) return
        onLiveText(currentKind, s?.toString().orEmpty(), false, false)
      }
    }

  init {
    editText.addTextChangedListener(textWatcher)
    editText.setOnEditorActionListener { _, actionId, event ->
      val isSubmitAction =
        actionId == EditorInfo.IME_ACTION_SEARCH ||
          actionId == EditorInfo.IME_ACTION_DONE ||
          actionId == EditorInfo.IME_ACTION_GO ||
          actionId == EditorInfo.IME_ACTION_SEND ||
          actionId == EditorInfo.IME_ACTION_NEXT ||
          (event != null &&
            (event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
            event.action == KeyEvent.ACTION_DOWN)
      if (active && isSubmitAction) {
        close(submit = true, notifyJs = true)
        true
      } else {
        false
      }
    }
  }

  fun attachToContainer(): View {
    (editText.parent as? ViewGroup)?.removeView(editText)
    return editText
  }

  fun open(kind: String, initialValue: String) {
    if (released) return
    val normalizedKind = if (kind == "m3u") "m3u" else "search"
    currentKind = normalizedKind
    active = true
    val seq = ++sessionSeq
    onActiveChanged(true)

    editText.post {
      if (released || !active || seq != sessionSeq) return@post
      suppressWatcher = true
      try {
        editText.inputType =
          if (normalizedKind == "m3u") {
            InputType.TYPE_CLASS_TEXT or
              InputType.TYPE_TEXT_VARIATION_URI or
              InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
          } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
          }
        editText.imeOptions =
          (if (normalizedKind == "m3u") EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_SEARCH) or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI
        editText.setText(initialValue)
        editText.setSelection(initialValue.length.coerceAtLeast(0))
      } finally {
        suppressWatcher = false
      }
      editText.visibility = View.VISIBLE
      editText.requestFocus()

      val imm = editText.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
      imm?.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT)

      // Gentle follow-up for slower Android 7-10 CRT/LED TV boxes whose IME needs one frame after visibility change.
      editText.postDelayed({
        if (released || !active || seq != sessionSeq) return@postDelayed
        if (!editText.hasFocus()) editText.requestFocus()
        val imeVisible =
          ViewCompat.getRootWindowInsets(editText)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (!imeVisible) {
          ViewCompat.getWindowInsetsController(editText)?.show(WindowInsetsCompat.Type.ime())
          imm?.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT)
        }
      }, 120L)

      editText.postDelayed({
        if (released || !active || seq != sessionSeq) return@postDelayed
        val imeVisible =
          ViewCompat.getRootWindowInsets(editText)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (!imeVisible) {
          if (!editText.hasFocus()) editText.requestFocus()
          imm?.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT)
        }
      }, 300L)
    }
  }

  fun close(submit: Boolean = false, notifyJs: Boolean = false) {
    if (released) return
    val wasActive = active
    val kindSnap = currentKind
    val textSnap = editText.text?.toString().orEmpty()
    active = false
    sessionSeq++

    val imm = editText.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    runCatching {
      ViewCompat.getWindowInsetsController(editText)?.hide(WindowInsetsCompat.Type.ime())
    }
    runCatching {
      imm?.hideSoftInputFromWindow(editText.windowToken, 0)
    }
    editText.clearFocus()
    editText.visibility = View.GONE

    if (wasActive) {
      onActiveChanged(false)
      onReturnFocusToWebView()
      if (notifyJs) {
        onLiveText(kindSnap, textSnap, submit, true)
      }
    }
  }

  fun release() {
    if (released) return
    released = true
    val wasActive = active
    active = false
    sessionSeq++
    runCatching { editText.removeTextChangedListener(textWatcher) }
    runCatching { editText.setOnEditorActionListener(null) }
    val imm = editText.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    runCatching { imm?.hideSoftInputFromWindow(editText.windowToken, 0) }
    editText.visibility = View.GONE
    if (wasActive) {
      onActiveChanged(false)
    }
  }
}
