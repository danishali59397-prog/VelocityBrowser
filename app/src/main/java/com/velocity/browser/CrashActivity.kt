package com.velocity.browser

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * Pure Android View fallback crash-log screen running in an isolated `:crash` process.
 * Deliberately avoids Compose, Material3, Room, DataStore, and VelocityApplication so it
 * can reliably render the full stack trace even during an early startup crash.
 */
class CrashActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val traceFromIntent = intent?.getStringExtra(EXTRA_STACK_TRACE)
        val traceFromFile = runCatching {
            File(filesDir, CRASH_LOG_FILENAME).takeIf { it.exists() }?.readText()
        }.getOrNull()
        val fullTrace = traceFromIntent?.takeIf { it.isNotBlank() }
            ?: traceFromFile?.takeIf { it.isNotBlank() }
            ?: "No stack trace captured."

        val dp = { value: Int ->
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value.toFloat(),
                resources.displayMetrics
            ).toInt()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D14"))
            setPadding(dp(16), dp(40), dp(16), dp(24))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "Velocity Browser Crashed"
            setTextColor(Color.parseColor("#00E5FF"))
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "Copy or share this stack trace to diagnose the crash."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            setPadding(0, dp(4), 0, dp(12))
        }
        root.addView(subtitle)

        val cardBg = GradientDrawable().apply {
            setColor(Color.parseColor("#131A26"))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.parseColor("#26334A"))
        }

        val scrollView = ScrollView(this).apply {
            background = cardBg
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val hScroll = HorizontalScrollView(this).apply {
            isFillViewport = true
        }
        val traceView = TextView(this).apply {
            text = fullTrace
            setTextColor(Color.parseColor("#F0F4FA"))
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        hScroll.addView(traceView)
        scrollView.addView(hScroll)
        root.addView(scrollView)

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }

        val copyBtn = styledButton("Copy Log", "#00E5FF", "#0A0D14", dp).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) }
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Velocity Crash Log", fullTrace))
                Toast.makeText(this@CrashActivity, "Crash log copied", Toast.LENGTH_SHORT).show()
            }
        }
        val shareBtn = styledButton("Share", "#1B2436", "#F0F4FA", dp).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(4); marginEnd = dp(4) }
            setOnClickListener {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Velocity Browser Crash Log")
                    putExtra(Intent.EXTRA_TEXT, fullTrace)
                }
                runCatching { startActivity(Intent.createChooser(send, "Share Crash Log")) }
            }
        }
        val restartBtn = styledButton("Restart", "#1B2436", "#00E5FF", dp).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(6) }
            setOnClickListener {
                val launch = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                if (launch != null) startActivity(launch)
                finish()
            }
        }

        buttonRow.addView(copyBtn)
        buttonRow.addView(shareBtn)
        buttonRow.addView(restartBtn)
        root.addView(buttonRow)

        setContentView(root)
    }

    private fun styledButton(label: String, bgHex: String, fgHex: String, dp: (Int) -> Int): Button {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = dp(10).toFloat()
        }
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor(fgHex))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            background = bg
        }
    }

    companion object {
        const val EXTRA_STACK_TRACE = "extra_stack_trace"
        const val CRASH_LOG_FILENAME = "last_crash.txt"

        fun buildReport(thread: Thread, throwable: Throwable): String {
            val sb = StringBuilder()
            sb.append("Velocity Browser v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})\n")
            sb.append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • ${Build.MANUFACTURER} ${Build.MODEL}\n")
            sb.append("Thread: ${thread.name}\n")
            sb.append("Time: ${java.util.Date()}\n")
            sb.append("----------------------------------------\n")
            sb.append(android.util.Log.getStackTraceString(throwable))
            return sb.toString()
        }
    }
}
