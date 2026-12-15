package com.rangi.servers

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.DocumentsContract
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.math.abs

class OverlayService : Service() {

  private var windowManager: WindowManager? = null
  private var overlayView: View? = null
  private var overlayParams: WindowManager.LayoutParams? = null
  private var contentTextView: TextView? = null
  private var isOverlayAdded = false

  private var bubbleView: View? = null
  private var bubbleParams: WindowManager.LayoutParams? = null
  private var isBubbleAdded = false

  private var isMinimizedToBubble = false
  private var detectedPlayerName: String = ""
  private var currentInputText: String = ""
  private var lastForegroundPackage: String? = null

  private val handler = Handler(Looper.getMainLooper())
  private val targetMinecraftPackage = "com.mojang.minecraftpe"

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

  private val monitorRunnable = object : Runnable {
    override fun run() {
      val onMinecraft = isMinecraftInForeground()
      if (onMinecraft) {
        refreshFormattedText()
        if (isMinimizedToBubble) {
          hideLargeOverlay()
          showBubble()
        } else {
          hideBubble()
          showLargeOverlay()
        }
      } else {
        hideLargeOverlay()
        hideBubble()
      }
      handler.postDelayed(this, 500L)
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (windowManager == null) {
      windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    val dp = resources.displayMetrics.density

    if (overlayView == null) {
      overlayView = buildLargeOverlay(dp)
      overlayParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT
      ).apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        x = (12 * dp).toInt()
      }
    }

    if (bubbleView == null) {
      bubbleView = buildFloatingBubble(dp)
      bubbleParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = (16 * dp).toInt()
        y = (160 * dp).toInt()
      }
    }

    handler.removeCallbacks(monitorRunnable)
    handler.post(monitorRunnable)
    return START_STICKY
  }

  private fun isMinecraftInForeground(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return false
    val usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
      ?: return false

    val endTime = System.currentTimeMillis()
    val beginTime = endTime - 60_000L

    try {
      val events = usageStatsManager.queryEvents(beginTime, endTime)
      val event = UsageEvents.Event()
      while (events.hasNextEvent()) {
        events.getNextEvent(event)
        if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
          lastForegroundPackage = event.packageName
        }
      }
    } catch (_: Exception) {
    }

    if (lastForegroundPackage != null) {
      return lastForegroundPackage == targetMinecraftPackage
    }

    val stats = usageStatsManager.queryUsageStats(
      UsageStatsManager.INTERVAL_DAILY,
      beginTime,
      endTime
    )
    if (stats.isNullOrEmpty()) return false
    val recentPkg = stats.maxByOrNull { it.lastTimeUsed }?.packageName
    return recentPkg == targetMinecraftPackage
  }

  private fun showLargeOverlay() {
    val wm = windowManager ?: return
    val view = overlayView ?: return
    val params = overlayParams ?: return

    view.visibility = View.VISIBLE
    if (!isOverlayAdded) {
      try {
        wm.addView(view, params)
        isOverlayAdded = true
      } catch (_: Exception) {
      }
    }
  }

  private fun hideLargeOverlay() {
    val view = overlayView
    if (view != null && view.visibility != View.GONE) {
      view.visibility = View.GONE
    }
  }

  private fun showBubble() {
    val wm = windowManager ?: return
    val view = bubbleView ?: return
    val params = bubbleParams ?: return

    view.visibility = View.VISIBLE
    if (!isBubbleAdded) {
      try {
        wm.addView(view, params)
        isBubbleAdded = true
      } catch (_: Exception) {
      }
    }
  }

  private fun hideBubble() {
    val view = bubbleView
    if (view != null && view.visibility != View.GONE) {
      view.visibility = View.GONE
    }
  }

  private fun refreshFormattedText() {
    detectedPlayerName = readPlayerNameFromUriOrFiles()
    val raw = Config.buildMainOverlayText(detectedPlayerName, currentInputText)
    contentTextView?.text = formatText(raw)
  }

  private fun buildFloatingBubble(dp: Float): View {
    val sizePx = (48 * dp).toInt()
    val bubble = TextView(this).apply {
      text = "MC"
      setTextColor(Color.WHITE)
      textSize = 13f
      typeface = Typeface.DEFAULT_BOLD
      gravity = Gravity.CENTER
      layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
      background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor("#E61A1429"))
        setStroke((2f * dp).toInt(), Color.parseColor("#7C4DFF"))
      }
    }

    var initialX = 0
    var initialY = 0
    var initialTouchX = 0f
    var initialTouchY = 0f
    var moved = false

    bubble.setOnTouchListener { v, event ->
      val params = bubbleParams ?: return@setOnTouchListener false
      val wm = windowManager ?: return@setOnTouchListener false
      when (event.action) {
        MotionEvent.ACTION_DOWN -> {
          initialX = params.x
          initialY = params.y
          initialTouchX = event.rawX
          initialTouchY = event.rawY
          moved = false
          true
        }
        MotionEvent.ACTION_MOVE -> {
          val dx = (event.rawX - initialTouchX).toInt()
          val dy = (event.rawY - initialTouchY).toInt()
          if (abs(dx) > 8 || abs(dy) > 8) {
            moved = true
          }
          params.x = initialX + dx
          params.y = initialY + dy
          try {
            if (isBubbleAdded) {
              wm.updateViewLayout(v, params)
            }
          } catch (_: Exception) {
          }
          true
        }
        MotionEvent.ACTION_UP -> {
          if (!moved) {
            isMinimizedToBubble = false
            hideBubble()
            refreshFormattedText()
            showLargeOverlay()
          }
          true
        }
        else -> false
      }
    }

    return bubble
  }

  private fun buildLargeOverlay(dp: Float): View {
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
      isMinimizedToBubble = true
      hideLargeOverlay()
      if (isMinecraftInForeground()) {
        showBubble()
      }
    }
    container.addView(closeBtn)

    val scroll = ScrollView(this)
    val maxWidthPx = (365 * dp).toInt()
    val maxHeightPx = (265 * dp).toInt()
    scroll.layoutParams = LinearLayout.LayoutParams(maxWidthPx, maxHeightPx)

    val tv = TextView(this)
    tv.textSize = 11f
    tv.typeface = Typeface.MONOSPACE
    tv.setLineSpacing(0f, 1.15f)
    contentTextView = tv

    scroll.addView(tv)
    container.addView(scroll)

    val inputBox = EditText(this)
    inputBox.hint = "Enter code..."
    inputBox.setHintTextColor(Color.parseColor("#8888AA"))
    inputBox.setTextColor(Color.WHITE)
    inputBox.textSize = 11f
    inputBox.typeface = Typeface.MONOSPACE
    inputBox.setBackgroundColor(Color.parseColor("#26FFFFFF"))
    val inputPad = (6 * dp).toInt()
    inputBox.setPadding(inputPad, inputPad, inputPad, inputPad)
    val inputLp = LinearLayout.LayoutParams(
      LinearLayout.LayoutParams.MATCH_PARENT,
      LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply {
      topMargin = (6 * dp).toInt()
    }
    inputBox.layoutParams = inputLp
    inputBox.addTextChangedListener(object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
      override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
        currentInputText = s?.toString() ?: ""
        refreshFormattedText()
      }
      override fun afterTextChanged(s: Editable?) {}
    })
    container.addView(inputBox)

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

  private fun readPlayerNameFromUriOrFiles(): String {
    val prefs = getSharedPreferences("mc_prefs", Context.MODE_PRIVATE)
    val savedUriStr = prefs.getString("options_tree_uri", null)
    if (!savedUriStr.isNullOrEmpty()) {
      try {
        val treeUri = Uri.parse(savedUriStr)
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        contentResolver.query(
          childrenUri,
          arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
          ),
          null,
          null,
          null
        )?.use { cursor ->
          while (cursor.moveToNext()) {
            val docId = cursor.getString(0)
            val name = cursor.getString(1) ?: ""
            if (name.equals("options.txt", ignoreCase = true)) {
              val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
              val player = extractNameFromInputStream(contentResolver.openInputStream(fileUri))
              if (player.isNotEmpty()) return player
            }
          }
        }
      } catch (_: Exception) {
      }
    }

    return readPlayerNameFromFiles()
  }

  private fun readPlayerNameFromFiles(): String {
    val base = Environment.getExternalStorageDirectory()
    val directCandidates = listOf(
      File(base, "Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftpe/options.txt"),
      File("/storage/emulated/0/Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftpe/options.txt"),
      File(base, "games/com.mojang/minecraftpe/options.txt"),
      File(base, "Android/media/com.mojang.minecraftpe/games/com.mojang/minecraftpe/options.txt")
    )

    for (file in directCandidates) {
      val name = extractNameFromOptionsFile(file)
      if (name.isNotEmpty()) return name
    }

    val searchRoots = listOf(
      File(base, "Android/data/com.mojang.minecraftpe/files/games/com.mojang/minecraftpe"),
      File(base, "games/com.mojang")
    )
    for (root in searchRoots) {
      val found = findOptionsFileRecursive(root, depth = 0, maxDepth = 3)
      if (found != null) {
        val name = extractNameFromOptionsFile(found)
        if (name.isNotEmpty()) return name
      }
    }

    return ""
  }

  private fun findOptionsFileRecursive(dir: File, depth: Int, maxDepth: Int): File? {
    if (depth > maxDepth || !dir.exists() || !dir.isDirectory) return null
    val children = try {
      dir.listFiles()
    } catch (_: Exception) {
      null
    } ?: return null

    for (child in children) {
      if (child.isFile && child.name.equals("options.txt", ignoreCase = true)) {
        return child
      }
    }
    for (child in children) {
      if (child.isDirectory) {
        val match = findOptionsFileRecursive(child, depth + 1, maxDepth)
        if (match != null) return match
      }
    }
    return null
  }

  private fun extractNameFromOptionsFile(file: File): String {
    return try {
      if (!file.exists() || !file.canRead()) ""
      else file.inputStream().use { extractNameFromInputStream(it) }
    } catch (_: Exception) {
      ""
    }
  }

  private fun extractNameFromInputStream(inputStream: java.io.InputStream?): String {
    if (inputStream == null) return ""
    return try {
      inputStream.bufferedReader().useLines { lines ->
        for (line in lines) {
          val trimmed = line.trim()
          if (trimmed.startsWith("mp_username:", ignoreCase = true)) {
            val value = trimmed.substringAfter(":").trim()
            if (value.isNotEmpty()) return@useLines value
          }
        }
        ""
      }
    } catch (_: Exception) {
      ""
    }
  }

  override fun onDestroy() {
    handler.removeCallbacks(monitorRunnable)
    val wm = windowManager
    val large = overlayView
    if (wm != null && large != null && isOverlayAdded) {
      try {
        wm.removeView(large)
      } catch (_: Exception) {
      }
    }
    isOverlayAdded = false
    overlayView = null

    val bubble = bubbleView
    if (wm != null && bubble != null && isBubbleAdded) {
      try {
        wm.removeView(bubble)
      } catch (_: Exception) {
      }
    }
    isBubbleAdded = false
    bubbleView = null
    super.onDestroy()
  }
}
