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
import java.io.BufferedReader
import java.io.File
import java.io.FileReader

class OverlayService : Service() {

  private var leftPanelView: View? = null
  private var mainPanelView: View? = null

  private val mcColorMap: Map<Char, Int> = mapOf(
    '0' to Color.parseColor("#000000"),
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
    'f' to Color.parseColor("#FFFFFF")
  )

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (leftPanelView != null && mainPanelView != null) {
      refreshPlayerName()
      return START_STICKY
    }

    val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val dp = resources.displayMetrics.density
    val playerName = detectMinecraftPlayerName()

    leftPanelView = createPanelContainer(
      text = Config.buildLeftPanelText(playerName),
      dp = dp,
      widthDp = 235,
      heightDp = 250
    )

    mainPanelView = createPanelContainer(
      text = Config.MAIN_PANEL_TEXT,
      dp = dp,
      widthDp = 275,
      heightDp = 270
    )

    val leftParams = WindowManager.LayoutParams(
      WindowManager.LayoutParams.WRAP_CONTENT,
      WindowManager.LayoutParams.WRAP_CONTENT,
      WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
      PixelFormat.TRANSLUCENT
    ).apply {
      gravity = Gravity.START or Gravity.CENTER_VERTICAL
      x = (8 * dp).toInt()
    }

    val mainParams = WindowManager.LayoutParams(
      WindowManager.LayoutParams.WRAP_CONTENT,
      WindowManager.LayoutParams.WRAP_CONTENT,
      WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
      PixelFormat.TRANSLUCENT
    ).apply {
      gravity = Gravity.END or Gravity.CENTER_VERTICAL
      x = (8 * dp).toInt()
    }

    leftPanelView?.let { wm.addView(it, leftParams) }
    mainPanelView?.let { wm.addView(it, mainParams) }

    return START_STICKY
  }

  private fun refreshPlayerName() {
    val root = leftPanelView as? LinearLayout ?: return
    if (root.childCount < 2) return
    val scroll = root.getChildAt(1) as? ScrollView ?: return
    if (scroll.childCount < 1) return
    val tv = scroll.getChildAt(0) as? TextView ?: return
    tv.text = formatMinecraftText(Config.buildLeftPanelText(detectMinecraftPlayerName()))
  }

  private fun createPanelContainer(
    text: String,
    dp: Float,
    widthDp: Int,
    heightDp: Int
  ): View {
    return LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      val pad = (8 * dp).toInt()
      setPadding(pad, pad, pad, pad)
      background = GradientDrawable().apply {
        setColor(Color.parseColor("#D9101218"))
        cornerRadius = 10f * dp
        setStroke((1.5f * dp).toInt(), Color.parseColor("#7C4DFF"))
      }

      val closeBtn = TextView(this@OverlayService).apply {
        text = "✕"
        setTextColor(Color.parseColor("#FF5555"))
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.END
        setOnClickListener { stopSelf() }
      }
      addView(closeBtn)

      val scrollView = ScrollView(this@OverlayService).apply {
        layoutParams = LinearLayout.LayoutParams(
          (widthDp * dp).toInt(),
          (heightDp * dp).toInt()
        )
      }

      val textView = TextView(this@OverlayService).apply {
        this.text = formatMinecraftText(text)
        textSize = 9.5f
        typeface = Typeface.MONOSPACE
        setLineSpacing(0f, 1.1f)
      }

      scrollView.addView(textView)
      addView(scrollView)
    }
  }

  private fun formatMinecraftText(raw: String): CharSequence {
    val builder = SpannableStringBuilder()
    var currentColor: Int = Color.WHITE
    var isBold = false
    var i = 0

    while (i < raw.length) {
      if (raw[i] == '§' && i + 1 < raw.length) {
        val code = raw[i + 1].lowercaseChar()
        if (mcColorMap.containsKey(code)) {
          currentColor = mcColorMap[code] ?: Color.WHITE
          isBold = false
        } else if (code == 'l') {
          isBold = true
        } else if (code == 'r') {
          currentColor = Color.WHITE
          isBold = false
        }
        i += 2
      } else {
        val start = builder.length
        builder.append(raw[i])
        val end = builder.length
        builder.setSpan(
          ForegroundColorSpan(currentColor),
          start,
          end,
          Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        if (isBold) {
          builder.setSpan(
            StyleSpan(Typeface.BOLD),
            start,
            end,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
          )
        }
        i += 1
      }
    }
    return builder
  }

  private fun detectMinecraftPlayerName(): String {
    val extStorage = Environment.getExternalStorageDirectory()
    val candidateFiles = listOf(
      File(extStorage, "games/com.mojang/minecraftpe/options.txt"),
      File(extStorage, "Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftpe/options.txt")
    )

    for (file in candidateFiles) {
      try {
        if (file.exists() && file.canRead()) {
          val reader = BufferedReader(FileReader(file))
          reader.use { br ->
            var line: String? = br.readLine()
            while (line != null) {
              if (line.startsWith("mp_username:")) {
                val foundName = line.substringAfter("mp_username:").trim()
                if (foundName.isNotEmpty()) {
                  return foundName
                }
              }
              line = br.readLine()
            }
          }
        }
      } catch (_: Exception) {
      }
    }
    return "Введите ваш никнейм"
  }

  override fun onDestroy() {
    val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    leftPanelView?.let { view ->
      try {
        wm.removeView(view)
      } catch (_: Exception) {
      }
    }
    mainPanelView?.let { view ->
      try {
        wm.removeView(view)
      } catch (_: Exception) {
      }
    }
    leftPanelView = null
    mainPanelView = null
    super.onDestroy()
  }
}
