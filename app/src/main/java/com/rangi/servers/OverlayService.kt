package com.rangi.servers

import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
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
import java.util.Locale

class OverlayService : Service() {

  private var leftPanelView: View? = null
  private var mainPanelView: View? = null

  private val mcColorMap = mapOf(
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

  override fun attachBaseContext(newBase: Context) {
    val config = Configuration(newBase.resources.configuration)
    config.setLocale(Locale.JAPANESE)
    super.attachBaseContext(newBase.createConfigurationContext(config))
  }

  override fun onBind(i: Intent?): IBinder? = null

  override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
    if (leftPanelView != null && mainPanelView != null) {
      updatePlayerNameInLeftPanel()
      return START_STICKY
    }

    val wm = getSystemService(WINDOW_SERVICE) as WindowManager
    val dp = resources.displayMetrics.density
    val playerName = detectMinecraftPlayerName()

    val leftText = Config.buildLeftPanelText(playerName)
    val mainText = Config.MAIN_PANEL_TEXT

    leftPanelView = createPanelContainer(
      text = leftText,
      dp = dp,
      maxWidthDp = 240,
      maxHeightDp = 260,
      textSizeSp = 9.5f
    )

    mainPanelView = createPanelContainer(
      text = mainText,
      dp = dp,
      maxWidthDp = 280,
      maxHeightDp = 280,
      textSizeSp = 9.5f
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

    if (leftPanelView?.parent == null) {
      wm.addView(leftPanelView, leftParams)
    }
    if (mainPanelView?.parent == null) {
      wm.addView(mainPanelView, mainParams)
    }

    return START_STICKY
  }

  private fun updatePlayerNameInLeftPanel() {
    val root = leftPanelView as? LinearLayout ?: return
    val scroll = root.getChildAt(1) as? ScrollView ?: return
    val tv = scroll.getChildAt(0) as? TextView ?: return
    tv.text = formatMinecraftText(Config.buildLeftPanelText(detectMinecraftPlayerName()))
  }

  private fun createPanelContainer(
    text: String,
    dp: Float,
    maxWidthDp: Int,
    maxHeightDp: Int,
    textSizeSp: Float
  ): View {
    return LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      val pad = (8 * dp).toInt()
      setPadding(pad, pad, pad, pad)
      background = GradientDrawable().apply {
        setColor(0xD9101218.toInt())
        cornerRadius = 10 * dp
        setStroke((1.5f * dp).toInt(), 0xFF7C4DFF.toInt())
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
          (maxWidthDp * dp).toInt(),
          (maxHeightDp * dp).toInt()
        )
      }

      val textView = TextView(this@OverlayService).apply {
        this.text = formatMinecraftText(text)
        textSize = textSizeSp
        typeface = Typeface.MONOSPACE
        setLineSpacing(0f, 1.1f)
      }

      scrollView.addView(textView)
      addView(scrollView)
    }
  }

  private fun formatMinecraftText(raw: String): CharSequence {
    val builder = SpannableStringBuilder()
    var currentColor: Int? = Color.WHITE
    var isBold = false
    var i = 0

    while (i < raw.length) {
      if (raw[i] == '§' && i + 1 < raw.length) {
        val code = raw[i + 1].lowercaseChar()
        when {
          mcColorMap.containsKey(code) -> {
            currentColor = mcColorMap[code]
            isBold = false
          }
          code == 'l' -> {
            isBold = true
          }
          code == 'r' -> {
            currentColor = Color.WHITE
            isBold = false
          }
        }
        i += 2
      } else {
        val start = builder.length
        builder.append(raw[i])
        val end = builder.length
        currentColor?.let { color ->
          builder.setSpan(
            ForegroundColorSpan(color),
            start,
            end,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
          )
        }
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
    val possibleOptionsFiles = listOf(
      File(extStorage, "games/com.mojang/minecraftpe/options.txt"),
      File(extStorage, "Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftpe/options.txt")
    )

    for (file in possibleOptionsFiles) {
      try {
        if (file.exists() && file.canRead()) {
          file.forEachLine { line ->
            if (line.startsWith("mp_username:")) {
              val name = line.substringAfter("mp_username:").trim()
              if (name.isNotEmpty()) return name
            }
          }
        }
      } catch (_: Exception) {
      }
    }

    try {
      val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      val clipText = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
      if (!clipText.isNullOrEmpty() && !clipText.contains(" ") && clipText.length in 3..20 && !clipText.contains("§")) {
        return clipText
      }
    } catch (_: Exception) {
    }

    return "Введите ваш никнейм"
  }

  override fun onDestroy() {
    val wm = getSystemService(WINDOW_SERVICE) as WindowManager
    leftPanelView?.let {
      try {
        if (it.parent != null) wm.removeView(it)
      } catch (_: Exception) {
      }
    }
    mainPanelView?.let {
      try {
        if (it.parent != null) wm.removeView(it)
      } catch (_: Exception) {
      }
    }
    leftPanelView = null
    mainPanelView = null
    super.onDestroy()
  }
}
