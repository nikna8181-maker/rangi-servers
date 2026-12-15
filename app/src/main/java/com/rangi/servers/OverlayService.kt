package com.rangi.servers

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Environment
import android.os.IBinder
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

class OverlayService : Service() {

  private var windowManager: WindowManager? = null
  private var overlayView: View? = null
  private var overlayParams: WindowManager.LayoutParams? = null
  private var contentTextView: TextView? = null
  private var isAddedToWindow = false

  private val colors: Map<Char, Int> = mapOf(
    '0' to Color.BLACK,
    '1' to Color.parseColor("#0000AA"),
    '2' to Color.parseColor("#00AA00"),
    '3' to Color.parseColor("#00AAAA"),
    '4' to Color.parseColor("#AA0000"),
    '5' to Color.parseColor("#AA00AA"),
    '6' to Color.parseColor("#FFAA00"),
    '7' to Color.parseColor("#AAAAAA"),
    '8' to Color.parseColor("#555555"),
    '9' to Color.parseColor("#5555FF"),
    'a' to Color.parseColor("#55FF55"),
    'b' to Color.parseColor("#55FFFF"),
    'c' to Color.parseColor("#FF5555"),
    'd' to Color.parseColor("#FF55FF"),
    'e' to Color.parseColor("#FFFF55"),
    'f' to Color.WHITE
  )

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (windowManager == null) {
      windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    val playerName = readPlayerName()
    val formattedText = formatText(Config.buildMainOverlayText(playerName))

    if (overlayView == null) {
      val dp = resources.displayMetrics.density
      val built = buildLargeOverlay(dp, formattedText)
      overlayView = built

      overlayParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT
      ).apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        x = (12 * dp).toInt()
      }
    } else {
      contentTextView?.text = formattedText
    }

    showOverlay()
    return START_STICKY
  }

  private fun showOverlay() {
    val wm = windowManager ?: return
    val view = overlayView ?: return
    val params = overlayParams ?: return

    view.visibility = View.VISIBLE
    if (!isAddedToWindow) {
      try {
        wm.addView(view, params)
        isAddedToWindow = true
      } catch (_: Exception) {
      }
    }
  }

  private fun hideOverlayTemporarily() {
    overlayView?.visibility = View.GONE
  }

  private fun buildLargeOverlay(dp: Float, formattedText: CharSequence): View {
    val container = LinearLayout(this)
    container.orientation = LinearLayout.VERTICAL
    val pad = (12 * dp).toInt()
    container.setPadding(pad, pad, pad, pad)
    container.background = GradientDrawable().apply {
      setColor(Color.parseColor("#E6101218"))
      cornerRadius = 14f * dp
      setStroke((2f * dp).toInt(), Color.parseColor("#7C4DFF"))
    }

    val closeBtn = TextView(this)
    closeBtn.text = "✕"
    closeBtn.setTextColor(Color.parseColor("#FF5555"))
    closeBtn.textSize = 15f
    closeBtn.typeface = Typeface.DEFAULT_BOLD
    closeBtn.gravity = Gravity.END
    val btnPad = (4 * dp).toInt()
    closeBtn.setPadding(btnPad, 0, btnPad, btnPad)
    closeBtn.setOnClickListener {
      hideOverlayTemporarily()
    }
    container.addView(closeBtn)

    val scroll = ScrollView(this)
    val maxWidthPx = (360 * dp).toInt()
    val maxHeightPx = (310 * dp).toInt()
    scroll.layoutParams = LinearLayout.LayoutParams(maxWidthPx, maxHeightPx)

    val tv = TextView(this)
    tv.text = formattedText
    tv.textSize = 11f
    tv.typeface = Typeface.MONOSPACE
    tv.setLineSpacing(0f, 1.15f)
    contentTextView = tv

    scroll.addView(tv)
    container.addView(scroll)
    return container
  }

  private fun formatText(raw: String): CharSequence {
    val out = SpannableStringBuilder()
    var color = Color.WHITE
    var bold = false
    var idx = 0

    while (idx < raw.length) {
      if (raw[idx] == '§' && idx + 1 < raw.length) {
        val code = raw[idx + 1].lowercaseChar()
        if (colors.containsKey(code)) {
          color = colors[code] ?: Color.WHITE
          bold = false
        } else if (code == 'l') {
          bold = true
        } else if (code == 'r') {
          color = Color.WHITE
          bold = false
        }
        idx += 2
      } else {
        val start = out.length
        out.append(raw[idx])
        val end = out.length
        out.setSpan(ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (bold) {
          out.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        idx += 1
      }
    }
    return out
  }

  private fun readPlayerName(): String {
    val base = Environment.getExternalStorageDirectory()
    val paths = listOf(
      File(base, "games/com.mojang/minecraftpe/options.txt"),
      File(base, "Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftpe/options.txt"),
      File(base, "Android/media/com.mojang.minecraftpe/games/com.mojang/minecraftpe/options.txt")
    )
    for (file in paths) {
      try {
        if (file.exists() && file.canRead()) {
          for (line in file.readLines()) {
            if (line.startsWith("mp_username:")) {
              val found = line.substringAfter("mp_username:").trim()
              if (found.isNotEmpty()) return found
            }
          }
        }
      } catch (_: Exception) {
      }
    }
    return "    "
  }

  override fun onDestroy() {
    val wm = windowManager
    val view = overlayView
    if (wm != null && view != null && isAddedToWindow) {
      try {
        wm.removeView(view)
      } catch (_: Exception) {
      }
    }
    isAddedToWindow = false
    overlayView = null
    contentTextView = null
    super.onDestroy()
  }
}
