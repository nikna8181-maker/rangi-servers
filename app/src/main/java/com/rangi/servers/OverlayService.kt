package com.rangi.servers

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.random.Random

class OverlayService : Service() {

  private var windowManager: WindowManager? = null
  private var overlayView: View? = null
  private var overlayParams: WindowManager.LayoutParams? = null
  private var contentTextView: TextView? = null
  private var isOverlayAdded = false

  private var startButtonView: Button? = null
  private var startButtonParams: WindowManager.LayoutParams? = null
  private var isStartButtonAdded = false

  private var bubbleView: View? = null
  private var bubbleParams: WindowManager.LayoutParams? = null
  private var isBubbleAdded = false

  private var isMinimizedToBubble = false
  private var isAutomationLocked = false
  private var detectedPlayerName: String = ""
  private var selectedRank: String = ""
  private var currentInputText: String = ""
  private var lastForegroundPackage: String? = null
  private var dotStep = 0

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

  private val rankColorMap: Map<String, Int> by lazy {
    Ranks.list.associate { it.name to it.color }
  }

  private val monitorRunnable = object : Runnable {
    override fun run() {
      dotStep = (dotStep + 1) % 3
      val onMinecraft = isMinecraftInForeground()
      if (onMinecraft) {
        refreshFormattedText()
        refreshStartButtonState()
        val running = isAutomationLocked || (MinecraftAutoService.instance?.isRunning == true)
        if (running || isMinimizedToBubble) {
          hideLargeOverlay()
          showBubble()
        } else {
          hideBubble()
          showLargeOverlay()
        }
        showStartButton()
      } else {
        hideLargeOverlay()
        hideBubble()
        hideStartButton()
      }
      handler.postDelayed(this, 400L)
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
        gravity = Gravity.TOP or Gravity.START
        x = (10 * dp).toInt()
        y = (42 * dp).toInt()
      }
    }

    if (startButtonView == null) {
      startButtonView = buildStandaloneStartButton(dp)
      startButtonParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
      ).apply {
        // Positioned on the left side below the overlay
        gravity = Gravity.BOTTOM or Gravity.START
        x = (12 * dp).toInt()
        y = (18 * dp).toInt()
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
    if (isAutomationLocked) return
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

  private fun showStartButton() {
    val wm = windowManager ?: return
    val view = startButtonView ?: return
    val params = startButtonParams ?: return

    view.visibility = View.VISIBLE
    if (!isStartButtonAdded) {
      try {
        wm.addView(view, params)
        isStartButtonAdded = true
      } catch (_: Exception) {
      }
    }
  }

  private fun hideStartButton() {
    val view = startButtonView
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

  private fun refreshStartButtonState() {
    val btn = startButtonView ?: return
    val dp = resources.displayMetrics.density
    val service = MinecraftAutoService.instance
    val active = isAutomationLocked || (service?.isRunning == true)
    val inServer = service?.isInServer() ?: false

    btn.text = if (active) "■ إيقاف" else "▶ تشغيل"
    btn.alpha = if (active || inServer) 1.0f else 0.55f
    btn.background = GradientDrawable().apply {
      setColor(
        when {
          active -> Color.parseColor("#DC2626")
          inServer -> Color.parseColor("#16A34A")
          else -> Color.parseColor("#334155")
        }
      )
      cornerRadius = 10f * dp
      setStroke(
        (1.5f * dp).toInt(),
        when {
          active -> Color.parseColor("#FCA5A5")
          inServer -> Color.parseColor("#86EFAC")
          else -> Color.parseColor("#64748B")
        }
      )
    }
  }

  private fun buildStandaloneStartButton(dp: Float): Button {
    return Button(this).apply {
      text = "▶ تشغيل"
      textSize = 11f
      setTextColor(Color.WHITE)
      typeface = Typeface.DEFAULT_BOLD
      isAllCaps = false
      minHeight = 0
      minimumHeight = 0
      minWidth = 0
      minimumWidth = 0
      setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt())
      background = GradientDrawable().apply {
        setColor(Color.parseColor("#16A34A"))
        cornerRadius = 10f * dp
        setStroke((1.5f * dp).toInt(), Color.parseColor("#86EFAC"))
      }
      setOnClickListener {
        val service = MinecraftAutoService.instance ?: return@setOnClickListener
        if (service.isRunning) {
          service.stop()
          isAutomationLocked = false
          isMinimizedToBubble = false
          hideBubble()
          refreshFormattedText()
          showLargeOverlay()
          refreshStartButtonState()
        } else {
          if (!service.isInServer()) {
            return@setOnClickListener
          }
          isAutomationLocked = true
          isMinimizedToBubble = true
          hideLargeOverlay()
          showBubble()
          refreshStartButtonState()

          service.onStatus = { status ->
            if (status == "Completed" || status == "Stopped") {
              handler.postDelayed({
                isAutomationLocked = false
                isMinimizedToBubble = false
                hideBubble()
                refreshFormattedText()
                showLargeOverlay()
                refreshStartButtonState()
              }, 350L)
            }
          }
          val started = service.start()
          if (!started) {
            isAutomationLocked = false
            isMinimizedToBubble = false
            hideBubble()
            showLargeOverlay()
            refreshStartButtonState()
          }
        }
      }
    }
  }

  private fun currentDots(): String = when (dotStep) {
    0 -> "."
    1 -> ".."
    else -> "..."
  }

  private fun applyAnimatedDots(text: String): String {
    val dots = currentDots()
    return text
      .replace("Проверка аккаунта...", "Проверка аккаунта$dots")
      .replace("ожидание ...", "ожидание $dots")
      .replace("ожидающий ...", "ожидающий $dots")
  }

  private fun formatRankSlotLine(rank: String): String {
    val clean = rank.trim()
    val displayValue = if (clean.isEmpty()) "[          ]" else "[ $clean ]"
    return "▸ Выбранный ранг: $displayValue"
  }

  private fun formatCodeSlotLine(code: String): String {
    val clean = code.trim()
    val displayValue = if (clean.isEmpty()) "[          ]" else "[ $clean ]"
    return "▸ Вставьте код сюда: $displayValue"
  }

  private fun refreshFormattedText() {
    detectedPlayerName = readPlayerNameFromPrefs()
    selectedRank = readSelectedRankFromPrefs()

    val raw = Config.buildMainOverlayText(detectedPlayerName, currentInputText, selectedRank)
    val animated = applyAnimatedDots(raw)

    val rankLine = formatRankSlotLine(selectedRank)
    val codeLine = formatCodeSlotLine(currentInputText)

    val updatedText = if (animated.contains("▸ Вставьте код сюда:")) {
      animated.replace(
        Regex("▸ Вставьте код сюда:.*"),
        "$rankLine\n$codeLine"
      )
    } else {
      "$animated\n$rankLine\n$codeLine"
    }

    val formatted = SpannableStringBuilder(formatText(updatedText))
    val rankColor = rankColorMap[selectedRank.trim()]
    if (rankColor != null && selectedRank.trim().isNotEmpty()) {
      val rankStart = formatted.indexOf(selectedRank.trim())
      if (rankStart >= 0) {
        formatted.setSpan(
          ForegroundColorSpan(rankColor),
          rankStart,
          rankStart + selectedRank.trim().length,
          Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        formatted.setSpan(
          StyleSpan(Typeface.BOLD),
          rankStart,
          rankStart + selectedRank.trim().length,
          Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
      }
    }

    contentTextView?.text = formatted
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
          if (!moved && !isAutomationLocked && MinecraftAutoService.instance?.isRunning != true) {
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
    val rootFrame = FrameLayout(this)

    val container = LinearLayout(this)
    container.orientation = LinearLayout.VERTICAL
    val pad = (9 * dp).toInt()
    container.setPadding(pad, pad, pad, pad)
    container.background = GradientDrawable().apply {
      setColor(Color.parseColor("#E6101218"))
      cornerRadius = 12f * dp
      setStroke((1.5f * dp).toInt(), Color.parseColor("#7C4DFF"))
    }

    val closeBtn = TextView(this)
    closeBtn.text = "✕"
    closeBtn.setTextColor(Color.parseColor("#FF5555"))
    closeBtn.textSize = 13f
    closeBtn.typeface = Typeface.DEFAULT_BOLD
    closeBtn.gravity = Gravity.END
    val btnPad = (2 * dp).toInt()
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
    val maxWidthPx = (260 * dp).toInt()
    val maxHeightPx = (155 * dp).toInt()
    scroll.layoutParams = LinearLayout.LayoutParams(maxWidthPx, maxHeightPx)

    val tv = TextView(this)
    tv.textSize = 9.5f
    tv.typeface = Typeface.MONOSPACE
    tv.setLineSpacing(0f, 1.1f)
    contentTextView = tv

    scroll.addView(tv)
    container.addView(scroll)

    val inputBox = EditText(this)
    inputBox.hint = "Enter code..."
    inputBox.setHintTextColor(Color.parseColor("#8888AA"))
    inputBox.setTextColor(Color.WHITE)
    inputBox.textSize = 10f
    inputBox.typeface = Typeface.MONOSPACE
    inputBox.setBackgroundColor(Color.parseColor("#26FFFFFF"))
    val inputPad = (5 * dp).toInt()
    inputBox.setPadding(inputPad, inputPad, inputPad, inputPad)
    val inputLp = LinearLayout.LayoutParams(
      LinearLayout.LayoutParams.MATCH_PARENT,
      LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply {
      topMargin = (5 * dp).toInt()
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

    val snowOverlay = SnowOverlayView(this, dp).apply {
      layoutParams = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
      )
    }

    rootFrame.addView(container)
    rootFrame.addView(snowOverlay)

    return rootFrame
  }

  private class SnowOverlayView(context: Context, private val dp: Float) : View(context) {
    private data class Flake(
      var x: Float,
      var y: Float,
      val radius: Float,
      val speedY: Float,
      val driftX: Float,
      val alpha: Int
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      style = Paint.Style.FILL
    }
    private val flakes = mutableListOf<Flake>()
    private var initialized = false

    private fun initFlakes(w: Int, h: Int) {
      flakes.clear()
      val count = 18
      for (i in 0 until count) {
        flakes.add(
          Flake(
            x = Random.nextFloat() * w.coerceAtLeast(1),
            y = Random.nextFloat() * h.coerceAtLeast(1),
            radius = (1.2f + Random.nextFloat() * 1.8f) * dp,
            speedY = (0.7f + Random.nextFloat() * 1.4f) * dp,
            driftX = (-0.35f + Random.nextFloat() * 0.7f) * dp,
            alpha = Random.nextInt(90, 210)
          )
        )
      }
      initialized = true
    }

    override fun onDraw(canvas: Canvas) {
      super.onDraw(canvas)
      if (width <= 0 || height <= 0) return
      if (!initialized) {
        initFlakes(width, height)
      }

      for (flake in flakes) {
        flake.y += flake.speedY
        flake.x += flake.driftX
        if (flake.y > height) {
          flake.y = -flake.radius * 2
          flake.x = Random.nextFloat() * width
        }
        if (flake.x < 0) flake.x = width.toFloat()
        if (flake.x > width) flake.x = 0f

        paint.alpha = flake.alpha
        canvas.drawCircle(flake.x, flake.y, flake.radius, paint)
      }

      postInvalidateOnAnimation()
    }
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

  private fun readPlayerNameFromPrefs(): String {
    return getSharedPreferences("mc_prefs", Context.MODE_PRIVATE)
      .getString("manual_player_name", "")
      ?.trim()
      ?: ""
  }

  private fun readSelectedRankFromPrefs(): String {
    val prefs = getSharedPreferences("mc_prefs", Context.MODE_PRIVATE)
    val rankIndex = prefs.getInt("manual_player_rank", -1)
    if (rankIndex in Ranks.list.indices) {
      return Ranks.list[rankIndex].name
    }
    return ""
  }

  override fun onDestroy() {
    isAutomationLocked = false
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

    val startBtn = startButtonView
    if (wm != null && startBtn != null && isStartButtonAdded) {
      try {
        wm.removeView(startBtn)
      } catch (_: Exception) {
      }
    }
    isStartButtonAdded = false
    startButtonView = null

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
