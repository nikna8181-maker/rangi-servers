package com.rangi.servers

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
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
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class OverlayService : Service() {

  private var windowManager: WindowManager? = null
  private var overlayView: View? = null
  private var overlayParams: WindowManager.LayoutParams? = null
  private var contentTextView: TextView? = null
  private var isOverlayAdded = false

  private var rankButtonView: Button? = null
  private var rankButtonParams: WindowManager.LayoutParams? = null
  private var isRankButtonAdded = false

  private var bubbleView: View? = null
  private var bubbleParams: WindowManager.LayoutParams? = null
  private var isBubbleAdded = false

  private var loadingOverlayView: LoadingScreenView? = null
  private var loadingOverlayParams: WindowManager.LayoutParams? = null
  private var isLoadingOverlayAdded = false

  private var isMinimizedToBubble = false
  private var isAutomationLocked = false
  private var detectedPlayerName: String = ""
  private var selectedRank: String = ""
  private var currentInputText: String = ""
  private var lastForegroundPackage: String? = null
  private var lastEventTimestamp: Long = 0L
  private var dotStep = 0

  // Hide timer upon entering Minecraft (1 minute and 7 seconds = 67,000 ms)
  private var wasMinecraftInForeground = false
  private var hasEvaluatedInitialState = false
  private var buttonUnlockAtMillis = 0L
  private val enterMinecraftHideDurationMs = 67000L

  // Full-screen loading duration: 1 minute and 30 seconds = 90,000 ms
  private val loadingTotalDurationMs = 90000L
  private var loadingStartMillis = 0L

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
      val now = System.currentTimeMillis()
      val onMinecraft = isMinecraftInForeground()

      if (onMinecraft && (!wasMinecraftInForeground || !hasEvaluatedInitialState)) {
        buttonUnlockAtMillis = now + enterMinecraftHideDurationMs
      }
      wasMinecraftInForeground = onMinecraft
      hasEvaluatedInitialState = true

      if (onMinecraft) {
        refreshFormattedText()
        refreshRankButtonStyle()
        val service = MinecraftAutoService.instance
        val running = isAutomationLocked || (service?.isRunning == true)

        if (running) {
          hideLargeOverlay()
          hideBubble()
          showLoadingOverlay(now)
        } else {
          hideLoadingOverlay()
          if (isMinimizedToBubble) {
            hideLargeOverlay()
            showBubble()
          } else {
            hideBubble()
            showLargeOverlay()
          }
        }

        val inServer = service?.isActuallyInServer() ?: false
        if (now < buttonUnlockAtMillis || (!inServer && !running)) {
          hideRankButton()
        } else {
          showRankButton()
        }
      } else {
        hideLargeOverlay()
        hideBubble()
        hideRankButton()
        if (!isAutomationLocked) {
          hideLoadingOverlay()
        }
      }
      handler.postDelayed(this, 100L)
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (windowManager == null) {
      windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    wasMinecraftInForeground = false
    hasEvaluatedInitialState = false
    buttonUnlockAtMillis = 0L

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
        y = (18 * dp).toInt()
      }
    }

    if (rankButtonView == null) {
      rankButtonView = buildStandaloneRankButton(dp)
      rankButtonParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
      ).apply {
        gravity = Gravity.TOP or Gravity.END
        x = (16 * dp).toInt()
        y = (14 * dp).toInt()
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
        y = (140 * dp).toInt()
      }
    }

    if (loadingOverlayView == null) {
      loadingOverlayView = LoadingScreenView(this, dp)
      loadingOverlayParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
      ).apply {
        gravity = Gravity.TOP or Gravity.START
      }
    }

    handler.removeCallbacks(monitorRunnable)
    handler.post(monitorRunnable)
    return START_STICKY
  }

  private fun showLoadingOverlay(now: Long) {
    val wm = windowManager ?: return
    val view = loadingOverlayView ?: return
    val params = loadingOverlayParams ?: return

    if (loadingStartMillis == 0L) {
      loadingStartMillis = now
    }
    val elapsed = (now - loadingStartMillis).coerceAtLeast(0L)
    val progress = (elapsed.toFloat() / loadingTotalDurationMs.toFloat()).coerceIn(0f, 1f)
    view.updateProgress(progress, elapsed)

    view.visibility = View.VISIBLE
    if (!isLoadingOverlayAdded) {
      try {
        wm.addView(view, params)
        isLoadingOverlayAdded = true
      } catch (_: Exception) {
      }
    }
  }

  private fun hideLoadingOverlay() {
    loadingStartMillis = 0L
    val view = loadingOverlayView
    if (view != null && view.visibility != View.GONE) {
      view.visibility = View.GONE
    }
  }

  private fun finishAutomationSession() {
    isAutomationLocked = false
    isMinimizedToBubble = false
    loadingStartMillis = 0L
    hideLoadingOverlay()
    hideBubble()
    refreshFormattedText()
    showLargeOverlay()
    refreshRankButtonStyle()
  }

  private fun isMinecraftInForeground(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return false
    val usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
      ?: return false

    val endTime = System.currentTimeMillis()
    val beginTime = if (lastEventTimestamp > 0L) {
      (lastEventTimestamp - 2000L).coerceAtLeast(endTime - 60_000L)
    } else {
      endTime - 60_000L
    }

    try {
      val events = usageStatsManager.queryEvents(beginTime, endTime)
      val event = UsageEvents.Event()
      while (events.hasNextEvent()) {
        events.getNextEvent(event)
        if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
          lastForegroundPackage = event.packageName
          if (event.timeStamp > lastEventTimestamp) {
            lastEventTimestamp = event.timeStamp
          }
        }
      }
    } catch (_: Exception) {
    }

    if (lastForegroundPackage != null) {
      return lastForegroundPackage == targetMinecraftPackage
    }

    val stats = usageStatsManager.queryUsageStats(
      UsageStatsManager.INTERVAL_DAILY,
      endTime - 60_000L,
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

  private fun showRankButton() {
    if (System.currentTimeMillis() < buttonUnlockAtMillis) {
      hideRankButton()
      return
    }
    val wm = windowManager ?: return
    val view = rankButtonView ?: return
    val params = rankButtonParams ?: return

    view.visibility = View.VISIBLE
    if (!isRankButtonAdded) {
      try {
        wm.addView(view, params)
        isRankButtonAdded = true
      } catch (_: Exception) {
      }
    }
  }

  private fun hideRankButton() {
    val view = rankButtonView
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

  private fun refreshRankButtonStyle() {
    val btn = rankButtonView ?: return
    val dp = resources.displayMetrics.density
    val service = MinecraftAutoService.instance
    val active = isAutomationLocked || (service?.isRunning == true)

    btn.text = if (active) "Остановить" else "Перейти к следующему рангу"
    btn.alpha = 1.0f
    btn.background = GradientDrawable().apply {
      setColor(
        if (active) Color.parseColor("#DC2626") else Color.parseColor("#1D4ED8")
      )
      cornerRadius = 8f * dp
      setStroke(
        (1.5f * dp).toInt(),
        if (active) Color.parseColor("#FCA5A5") else Color.parseColor("#60A5FA")
      )
    }
  }

  private fun buildStandaloneRankButton(dp: Float): Button {
    return Button(this).apply {
      text = "Перейти к следующему рангу"
      textSize = 10f
      setTextColor(Color.WHITE)
      typeface = Typeface.DEFAULT_BOLD
      isAllCaps = false
      minHeight = 0
      minimumHeight = 0
      minWidth = 0
      minimumWidth = 0
      setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
      background = GradientDrawable().apply {
        setColor(Color.parseColor("#1D4ED8"))
        cornerRadius = 8f * dp
        setStroke((1.5f * dp).toInt(), Color.parseColor("#60A5FA"))
      }
      setOnClickListener {
        if (System.currentTimeMillis() < buttonUnlockAtMillis) {
          return@setOnClickListener
        }
        val service = MinecraftAutoService.instance ?: return@setOnClickListener
        if (service.isRunning) {
          service.stop()
          finishAutomationSession()
        } else {
          if (!service.isActuallyInServer()) {
            hideRankButton()
            return@setOnClickListener
          }
          isAutomationLocked = true
          isMinimizedToBubble = true
          loadingStartMillis = System.currentTimeMillis()
          hideLargeOverlay()
          hideBubble()
          showLoadingOverlay(loadingStartMillis)
          refreshRankButtonStyle()

          service.onStatus = { status ->
            if (status == "Completed" || status == "Stopped") {
              val remaining = (loadingStartMillis + loadingTotalDurationMs - System.currentTimeMillis())
                .coerceAtLeast(350L)
              handler.postDelayed({
                finishAutomationSession()
              }, remaining)
            }
          }
          val started = service.start(startDelayMs = 1500L)
          if (!started) {
            finishAutomationSession()
          }
        }
      }
    }
  }

  /**
   * Full-screen loading view with birch-forest atmosphere, "LOADING" title,
   * slow 90-second progress bar (0% -> 100%), and a running character on top.
   */
  private class LoadingScreenView(context: Context, private val dp: Float) : View(context) {
    private var progress: Float = 0f
    private var elapsedMs: Long = 0L

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val treePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val foliagePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val groundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
      textAlign = Paint.Align.CENTER
      setShadowLayer(18f * dp, 0f, 3f * dp, Color.parseColor("#CC0A192F"))
    }
    private val percentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#E2E8F0")
      typeface = Typeface.MONOSPACE
      textAlign = Paint.Align.CENTER
      setShadowLayer(8f * dp, 0f, 2f * dp, Color.BLACK)
    }
    private val barFramePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val limbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
      isClickable = true
      isFocusable = true
    }

    @Suppress("DEPRECATION")
    override fun onTouchEvent(event: MotionEvent): Boolean {
      // Absorb all touches during loading so accidental screen taps are blocked
      return true
    }

    fun updateProgress(newProgress: Float, newElapsedMs: Long) {
      progress = newProgress.coerceIn(0f, 1f)
      elapsedMs = newElapsedMs
      invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
      super.onSizeChanged(w, h, oldw, oldh)
      if (w <= 0 || h <= 0) return

      bgPaint.shader = LinearGradient(
        0f, 0f, 0f, h.toFloat(),
        intArrayOf(
          Color.parseColor("#1D3557"),
          Color.parseColor("#2B4C7E"),
          Color.parseColor("#2E5A44"),
          Color.parseColor("#183322")
        ),
        floatArrayOf(0f, 0.42f, 0.78f, 1f),
        Shader.TileMode.CLAMP
      )

      groundPaint.shader = LinearGradient(
        0f, h * 0.72f, 0f, h.toFloat(),
        intArrayOf(
          Color.parseColor("#38761D"),
          Color.parseColor("#1E4620")
        ),
        null,
        Shader.TileMode.CLAMP
      )

      titlePaint.textSize = (w * 0.11f).coerceIn(34f * dp, 68f * dp)
      percentPaint.textSize = (w * 0.036f).coerceIn(12f * dp, 18f * dp)
    }

    override fun onDraw(canvas: Canvas) {
      super.onDraw(canvas)
      val w = width.toFloat()
      val h = height.toFloat()
      if (w <= 0f || h <= 0f) return

      // 1. Background sky & forest depth
      canvas.drawRect(0f, 0f, w, h, bgPaint)

      // Birch trunks
      val trunkWidth = (18f * dp)
      val trunkPositions = listOf(0.11f, 0.25f, 0.42f, 0.66f, 0.84f)
      trunkPositions.forEachIndexed { idx, frac ->
        val tx = w * frac
        treePaint.color = Color.parseColor("#C8D6E5")
        canvas.drawRect(tx, h * 0.05f, tx + trunkWidth, h * 0.76f, treePaint)

        treePaint.color = Color.parseColor("#475569")
        for (b in 0..4) {
          val by = h * (0.14f + b * 0.12f) + (idx % 2) * 8f * dp
          canvas.drawRect(tx + 2f * dp, by, tx + trunkWidth - 3f * dp, by + 4f * dp, treePaint)
        }

        foliagePaint.color = if (idx % 2 == 0) {
          Color.parseColor("#3B7A57")
        } else {
          Color.parseColor("#2D6A4F")
        }
        canvas.drawRect(tx - 24f * dp, h * 0.03f, tx + trunkWidth + 24f * dp, h * 0.22f, foliagePaint)
      }

      // Ground
      canvas.drawRect(0f, h * 0.74f, w, h, groundPaint)

      // Ambient glowing motes
      val moteCount = 14
      for (i in 0 until moteCount) {
        val mx = ((w * ((i * 0.17f + elapsedMs * 0.000015f) % 1f)))
        val my = (h * (0.20f + ((i * 0.13f) % 0.50f))) + sin(elapsedMs * 0.003 + i).toFloat() * 6f * dp
        sparkPaint.color = Color.parseColor("#88BAE6FD")
        canvas.drawCircle(mx, my, 2.2f * dp, sparkPaint)
      }

      // 2. Center "LOADING" title
      canvas.drawText("LOADING", w * 0.5f, h * 0.42f, titlePaint)

      // 3. Progress bar at bottom-center (like second reference image)
      val barWidth = (w * 0.68f).coerceAtLeast(180f * dp)
      val barHeight = (16f * dp).coerceAtLeast(14f)
      val barLeft = (w - barWidth) * 0.5f
      val barTop = h * 0.78f
      val barRight = barLeft + barWidth
      val barBottom = barTop + barHeight

      barFramePaint.color = Color.parseColor("#1E293B")
      barFramePaint.style = Paint.Style.FILL
      canvas.drawRoundRect(
        RectF(barLeft - 3f * dp, barTop - 3f * dp, barRight + 3f * dp, barBottom + 3f * dp),
        8f * dp,
        8f * dp,
        barFramePaint
      )

      barFramePaint.color = Color.parseColor("#94A3B8")
      barFramePaint.style = Paint.Style.STROKE
      barFramePaint.strokeWidth = 1.6f * dp
      canvas.drawRoundRect(
        RectF(barLeft - 3f * dp, barTop - 3f * dp, barRight + 3f * dp, barBottom + 3f * dp),
        8f * dp,
        8f * dp,
        barFramePaint
      )

      val fillWidth = (barWidth * progress).coerceAtLeast(0f)
      if (fillWidth > 0f) {
        barFillPaint.shader = LinearGradient(
          barLeft, barTop, barLeft + fillWidth.coerceAtLeast(1f), barBottom,
          intArrayOf(
            Color.parseColor("#60A5FA"),
            Color.parseColor("#E0F2FE"),
            Color.parseColor("#FFFFFF")
          ),
          null,
          Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(
          RectF(barLeft, barTop, barLeft + fillWidth, barBottom),
          6f * dp,
          6f * dp,
          barFillPaint
        )
        barFillPaint.shader = null
      }

      // 4. Running chibi character moving along the progress bar
      val runnerX = (barLeft + fillWidth).coerceIn(barLeft + 10f * dp, barRight - 10f * dp)
      val stridePhase = (elapsedMs / 95.0)
      val bounceY = abs(sin(stridePhase)).toFloat() * 4.5f * dp
      val swing = sin(stridePhase).toFloat() * 9f * dp
      val runnerBaseY = barTop - 4f * dp - bounceY

      // Motion lines behind runner
      limbPaint.color = Color.parseColor("#CBD5E1")
      limbPaint.style = Paint.Style.STROKE
      limbPaint.strokeWidth = 2f * dp
      canvas.drawLine(runnerX - 18f * dp, runnerBaseY - 12f * dp, runnerX - 12f * dp, runnerBaseY - 12f * dp, limbPaint)
      canvas.drawLine(runnerX - 20f * dp, runnerBaseY - 6f * dp, runnerX - 13f * dp, runnerBaseY - 6f * dp, limbPaint)

      // Legs (running stride)
      limbPaint.color = Color.parseColor("#111827")
      limbPaint.strokeWidth = 3.5f * dp
      canvas.drawLine(runnerX - 2f * dp, runnerBaseY - 10f * dp, runnerX - 2f * dp + swing, runnerBaseY, limbPaint)
      canvas.drawLine(runnerX + 2f * dp, runnerBaseY - 10f * dp, runnerX + 2f * dp - swing, runnerBaseY, limbPaint)

      // Torso (dark outfit)
      bodyPaint.color = Color.parseColor("#1E293B")
      canvas.drawRoundRect(
        RectF(runnerX - 5.5f * dp, runnerBaseY - 21f * dp, runnerX + 5.5f * dp, runnerBaseY - 9f * dp),
        3f * dp,
        3f * dp,
        bodyPaint
      )

      // Arms (opposite stride)
      limbPaint.strokeWidth = 2.8f * dp
      canvas.drawLine(runnerX, runnerBaseY - 19f * dp, runnerX - swing * 0.7f, runnerBaseY - 12f * dp, limbPaint)

      // Head
      val headCenterY = runnerBaseY - 28f * dp
      headPaint.color = Color.parseColor("#FDE68A")
      canvas.drawCircle(runnerX, headCenterY, 8.2f * dp, headPaint)

      // Fluffy dark hair
      hairPaint.color = Color.parseColor("#111827")
      canvas.drawArc(
        RectF(runnerX - 9f * dp, headCenterY - 9.5f * dp, runnerX + 9f * dp, headCenterY + 2f * dp),
        175f,
        195f,
        true,
        hairPaint
      )

      // Eyes
      eyePaint.color = Color.parseColor("#111827")
      canvas.drawCircle(runnerX + 2f * dp, headCenterY + 1f * dp, 1.4f * dp, eyePaint)
      canvas.drawCircle(runnerX + 6f * dp, headCenterY + 1f * dp, 1.4f * dp, eyePaint)

      // 5. Percentage text below bar
      val pct = (progress * 100f).toInt().coerceIn(0, 100)
      canvas.drawText("$pct%", w * 0.5f, barBottom + 20f * dp, percentPaint)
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
    val padH = (8 * dp).toInt()
    val padV = (6 * dp).toInt()
    container.setPadding(padH, padV, padH, padV)
    container.background = GradientDrawable().apply {
      setColor(Color.parseColor("#E6101218"))
      cornerRadius = 12f * dp
      setStroke((1.5f * dp).toInt(), Color.parseColor("#7C4DFF"))
    }

    val closeBtn = TextView(this)
    closeBtn.text = "✕"
    closeBtn.setTextColor(Color.parseColor("#FF5555"))
    closeBtn.textSize = 12f
    closeBtn.typeface = Typeface.DEFAULT_BOLD
    closeBtn.gravity = Gravity.END
    val btnPad = (1 * dp).toInt()
    closeBtn.setPadding(btnPad, 0, btnPad, btnPad)
    closeBtn.setOnClickListener {
      isMinimizedToBubble = true
      hideLargeOverlay()
      if (isMinecraftInForeground()) {
        showBubble()
      }
    }
    container.addView(closeBtn)

    val tv = TextView(this).apply {
      textSize = 8.8f
      typeface = Typeface.MONOSPACE
      setLineSpacing(0f, 1.05f)
      maxWidth = (285 * dp).toInt()
      layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
      )
    }
    contentTextView = tv
    container.addView(tv)

    val inputBox = EditText(this)
    inputBox.hint = "Enter code..."
    inputBox.setHintTextColor(Color.parseColor("#8888AA"))
    inputBox.setTextColor(Color.WHITE)
    inputBox.textSize = 9.5f
    inputBox.typeface = Typeface.MONOSPACE
    inputBox.setBackgroundColor(Color.parseColor("#26FFFFFF"))
    val inputPad = (4 * dp).toInt()
    inputBox.setPadding(inputPad, inputPad, inputPad, inputPad)
    val inputLp = LinearLayout.LayoutParams(
      LinearLayout.LayoutParams.MATCH_PARENT,
      LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply {
      topMargin = (4 * dp).toInt()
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

    val loading = loadingOverlayView
    if (wm != null && loading != null && isLoadingOverlayAdded) {
      try {
        wm.removeView(loading)
      } catch (_: Exception) {
      }
    }
    isLoadingOverlayAdded = false
    loadingOverlayView = null

    val large = overlayView
    if (wm != null && large != null && isOverlayAdded) {
      try {
        wm.removeView(large)
      } catch (_: Exception) {
      }
    }
    isOverlayAdded = false
    overlayView = null

    val rankBtn = rankButtonView
    if (wm != null && rankBtn != null && isRankButtonAdded) {
      try {
        wm.removeView(rankBtn)
      } catch (_: Exception) {
      }
    }
    isRankButtonAdded = false
    rankButtonView = null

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
