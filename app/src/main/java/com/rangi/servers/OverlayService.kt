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

  private var rankButtonView: Button? = null
  private var rankButtonParams: WindowManager.LayoutParams? = null
  private var isRankButtonAdded = false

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
        refreshRankButtonStyle()
        val running = isAutomationLocked || (MinecraftAutoService.instance?.isRunning == true)
        if (running || isMinimizedToBubble) {
          hideLargeOverlay()
          showBubble()
        } else {
          hideBubble()
          showLargeOverlay()
        }
        showRankButton()
      } else {
        hideLargeOverlay()
        hideBubble()
        hideRankButton()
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
        y = (20 * dp).toInt()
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
        // Standalone top-right position inside the red box drawn in the screenshot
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

  private fun showRankButton() {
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
    val inServer = service?.isReadyInServer() ?: false

    btn.text = if (active) "Остановить" else "Перейти к следующему рангу"
    btn.alpha = if (active || inServer) 1.0f else 0.55f
    btn.background = GradientDrawable().apply {
      setColor(
        when {
          active -> Color.parseColor("#DC2626")
          inServer -> Color.parseColor("#1D4ED8")
          else -> Color.parseColor("#334155")
        }
      )
      cornerRadius = 8f * dp
      setStroke(
        (1.5f * dp).toInt(),
        when {
          active -> Color.parseColor("#FCA5A5")
          inServer -> Color.parseColor("#60A5FA")
          else -> Color.parseColor("#64748B")
        }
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
        val service = MinecraftAutoService.instance ?: return@setOnClickListener
        if (service.isRunning) {
          service.stop()
          isAutomationLocked = false
          isMinimizedToBubble = false
          hideBubble()
          refreshFormattedText()
          showLargeOverlay()
          refreshRankButtonStyle()
        } else {
          if (!service.isReadyInServer
