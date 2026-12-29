package com.velocity.browser.ui.components

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextTertiary

/**
 * Privacy-hardened text input backed by native EditText so EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
 * and TYPE_TEXT_FLAG_NO_SUGGESTIONS are guaranteed at the OS InputConnection level (preventing Gboard
 * and other IMEs from learning, logging, or syncing typed URLs and search queries).
 */
@Composable
fun PrivateInputField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    imeAction: Int = EditorInfo.IME_ACTION_GO,
    isUrlInput: Boolean = false,
    textSizeSp: Float = 14f,
    textColor: androidx.compose.ui.graphics.Color = TextPrimary,
    hintColor: androidx.compose.ui.graphics.Color = TextTertiary,
    cursorColor: androidx.compose.ui.graphics.Color = ElectricCyan,
    autoFocus: Boolean = false,
    selectAllOnFocus: Boolean = false,
    onSubmit: (String) -> Unit = {}
) {
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnSubmit by rememberUpdatedState(onSubmit)
    var editTextRef by remember { mutableStateOf<EditText?>(null) }

    LaunchedEffect(autoFocus, editTextRef) {
        if (autoFocus) {
            val et = editTextRef ?: return@LaunchedEffect
            et.post {
                et.requestFocus()
                if (selectAllOnFocus && et.text.isNotEmpty()) et.selectAll()
                val imm = et.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            EditText(ctx).apply {
                background = null
                setPadding(0, 0, 0, 0)
                gravity = Gravity.CENTER_VERTICAL
                isSingleLine = true
                maxLines = 1
                setTextColor(textColor.toArgb())
                setHintTextColor(hintColor.toArgb())
                this.hint = hint
                setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)

                val variation = if (isUrlInput) {
                    InputType.TYPE_TEXT_VARIATION_URI
                } else {
                    InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
                }
                inputType = InputType.TYPE_CLASS_TEXT or
                    variation or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

                imeOptions = imeAction or
                    EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
                    EditorInfo.IME_FLAG_NO_EXTRACT_UI

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        textCursorDrawable = GradientDrawable().apply {
                            setSize(4, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 18f, resources.displayMetrics).toInt())
                            setColor(cursorColor.toArgb())
                        }
                    }
                }
                highlightColor = Color.argb(72, Color.red(cursorColor.toArgb()), Color.green(cursorColor.toArgb()), Color.blue(cursorColor.toArgb()))
                setSelectAllOnFocus(selectAllOnFocus)
                importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS

                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        val next = s?.toString().orEmpty()
                        if (tag != next) {
                            tag = next
                            currentOnValueChange(next)
                        }
                    }
                })

                setOnEditorActionListener { v, actionId, _ ->
                    if (actionId == imeAction || actionId == EditorInfo.IME_ACTION_DONE ||
                        actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH
                    ) {
                        val submitted = v.text?.toString()?.trim().orEmpty()
                        val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.hideSoftInputFromWindow(v.windowToken, 0)
                        currentOnSubmit(submitted)
                        true
                    } else {
                        false
                    }
                }

                setText(value)
                tag = value
                setSelection(value.length)
                editTextRef = this
            }
        },
        update = { et ->
            if (et.text?.toString() != value) {
                et.tag = value
                et.setText(value)
                et.setSelection(value.length.coerceAtLeast(0))
            }
            if (et.hint?.toString() != hint) et.hint = hint
            et.setTextColor(textColor.toArgb())
            et.setHintTextColor(hintColor.toArgb())
            // Keep IME no-personalized-learning flag locked on every update
            et.imeOptions = imeAction or
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
                EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
    )
}
