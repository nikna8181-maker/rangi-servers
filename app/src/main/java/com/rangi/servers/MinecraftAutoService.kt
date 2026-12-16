package com.rangi.servers

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class MinecraftAutoService : AccessibilityService() {

  private class Step(
    val name: String,
    val delayMs: Long,
    val action: (done: () -> Unit) -> Unit
  )

  private val handler = Handler(Looper.getMainLooper())
  private val steps = ArrayList<Step>()
  private var runId = 0

  @Volatile
  var isRunning = false
    private set

  var onStatus: ((String) -> Unit)? = null

  private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return
    val eventPkg = event.packageName?.toString()
    val activePkg = rootInActiveWindow?.packageName?.toString()
    val currentPkg = activePkg ?: eventPkg

    if (currentPkg != null && currentPkg != MINECRAFT_PACKAGE && isRunning) {
      stop()
    }
  }

  override fun onInterrupt() {
    stop()
  }

  override fun onDestroy() {
    stop()
    if (instance === this) instance = null
    super.onDestroy()
  }

  // ---------------------------------------------------------------------------
  // Public API
  // ---------------------------------------------------------------------------

  fun start(): Boolean {
    if (isRunning) {
      stop()
    }

    runId++
    steps.clear()
    isRunning = true

    buildOrderedSteps()
    report("Started")
    runNext(runId)
    return true
  }

  fun stop() {
    runId++
    handler.removeCallbacksAndMessages(null)
    steps.clear()
    isRunning = false
    report("Stopped")
  }

  fun resetEmailLock() {
    // Kept for compatibility
  }

  fun setPoint(key: String, xFraction: Float, yFraction: Float) {
    prefs.edit()
      .putFloat(key + "_x", xFraction)
      .putFloat(key + "_y", yFraction)
      .apply()
  }

  fun resetPoints() {
    prefs.edit().clear().apply()
  }

  // ---------------------------------------------------------------------------
  // Sequence: chat -> /addemail -> pause -> send -> wait 1s -> box1 -> pause -> box2 -> pause -> submit
  // ---------------------------------------------------------------------------

  private fun buildOrderedSteps() {
    steps.clear()

    // 1. Tap chat icon
    steps.add(tapStep("open chat", 0L, CHAT_ICON))

    // 2. Tap chat input box, set /addemail, and pause briefly
    steps.add(
      tapAndFillStep(
        name = "type addemail",
        delayMs = 250L,
        fieldIndex = 0,
        text = CHAT_COMMAND,
        pointKey = CHAT_INPUT
      )
    )
    steps.add(waitStep("pause after command", 250L))

    // 3. Tap send button and wait 1 second for email dialog
    steps.add(tapStep("send command", 100L, SEND_ARROW))
    steps.add(waitStep("wait email dialog", AFTER_SEND_WAIT_MS))

    // 4. Tap first email frame, put email, and pause
    steps.add(
      tapAndFillStep(
        name = "first email frame",
        delayMs = 150L,
        fieldIndex = 0,
        text = TARGET_EMAIL,
        pointKey = EMAIL_FIRST
      )
    )
    steps.add(waitStep("pause after first frame", 300L))

    // 5. Tap second email frame, put same email, and pause
    steps.add(
      tapAndFillStep(
        name = "second email frame",
        delayMs = 150L,
        fieldIndex = 1,
        text = TARGET_EMAIL,
        pointKey = EMAIL_SECOND
      )
    )
    steps.add(waitStep("pause after second frame", 300L))

    // 6. Tap final confirmation frame (Submit)
    steps.add(tapStep("confirm submit frame", 200L, SUBMIT_BUTTON))
  }

  private fun runNext(id: Int) {
    if (id != runId) return
    if (steps.isEmpty()) {
      isRunning = false
      report("Completed")
      return
    }
    val step = steps.removeAt(0)

    handler.postDelayed({
      if (id != runId) return@postDelayed
      try {
        step.action {
          if (id == runId) {
            runNext(id)
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Step error: " + step.name, e)
        if (id == runId) {
          runNext(id)
        }
      }
    }, step.delayMs)
  }

  private fun report(message: String) {
    Log.i(TAG, message)
    handler.post {
      onStatus?.invoke(message)
    }
  }

  // ---------------------------------------------------------------------------
  // Step builders
  // ---------------------------------------------------------------------------

  private fun waitStep(name: String, delayMs: Long): Step {
    return Step(name, delayMs) { done ->
      done()
    }
  }

  private fun tapStep(name: String, delayMs: Long, key: String): Step {
    return Step(name, delayMs) { done ->
      tapAt(point(key)) {
        done()
      }
    }
  }

  private fun tapAndFillStep(
    name: String,
    delayMs: Long,
    fieldIndex: Int,
    text: String,
    pointKey: String
  ): Step {
    return Step(name, delayMs) { done ->
      tapAt(point(pointKey)) {
        handler.postDelayed({
          val editables = findMinecraftEditableNodes()
          if (editables.isNotEmpty()) {
            val idx = if (editables.size >= 2) {
              minOf(fieldIndex, editables.size - 1)
            } else {
              0
            }
            setNodeText(editables[idx], text)
          }
          done()
        }, 140L)
      }
    }
  }

  // ---------------------------------------------------------------------------
  // Minecraft-only editable node helpers (ignores overlay fields completely)
  // ---------------------------------------------------------------------------

  private fun findMinecraftEditableNodes(): List<AccessibilityNodeInfo> {
    val root = rootInActiveWindow ?: return emptyList()
    if (root.packageName?.toString() != MINECRAFT_PACKAGE) return emptyList()

    val result = ArrayList<AccessibilityNodeInfo>()
    collectMinecraftEditable(root, result)
    if (result.isEmpty()) {
      val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
      if (focused != null && focused.isEditable && !isOverlayNode(focused)) {
        result.add(focused)
      }
    }
    return result
  }

  private fun collectMinecraftEditable(
    node: AccessibilityNodeInfo,
    out: MutableList<AccessibilityNodeInfo>
  ) {
    if (isOverlayNode(node)) return
    if (node.isEditable) {
      out.add(node)
    }
    for (i in 0 until node.childCount) {
      val child = node.getChild(i) ?: continue
      collectMinecraftEditable(child, out)
    }
  }

  private fun isOverlayNode(node: AccessibilityNodeInfo): Boolean {
    val pkg = node.packageName?.toString() ?: ""
    if (pkg.isNotEmpty() && pkg != MINECRAFT_PACKAGE) return true
    val hint = node.hintText?.toString()?.lowercase() ?: ""
    val text = node.text?.toString()?.lowercase() ?: ""
    return hint.contains("enter code") || text.contains("enter code")
  }

  private fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
    node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
    val args = Bundle()
    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
    return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
  }

  // ---------------------------------------------------------------------------
  // Coordinate gestures
  // ---------------------------------------------------------------------------

  private fun tapAt(p: Pair<Float, Float>, done: () -> Unit) {
    val size = screenSize()
    val path = Path()
    path.moveTo(size.first * p.first, size.second * p.second)
    val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_DURATION)
    val gesture = GestureDescription.Builder().addStroke(stroke).build()

    val callback = object : GestureResultCallback() {
      override fun onCompleted(gestureDescription: GestureDescription?) {
        done()
      }

      override fun onCancelled(gestureDescription: GestureDescription?) {
        done()
      }
    }

    val dispatched = dispatchGesture(gesture, callback, handler)
    if (!dispatched) done()
  }

  private fun screenSize(): Pair<Float, Float> {
    val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    return if (Build.VERSION.SDK_INT >= 30) {
      val bounds = wm.currentWindowMetrics.bounds
      Pair(bounds.width().toFloat(), bounds.height().toFloat())
    } else {
      val m = DisplayMetrics()
      @Suppress("DEPRECATION")
      wm.defaultDisplay.getRealMetrics(m)
      Pair(m.widthPixels.toFloat(), m.heightPixels.toFloat())
    }
  }

  private fun point(key: String): Pair<Float, Float> {
    val d = DEFAULT_POINTS.getValue(key)
    return Pair(
      prefs.getFloat(key + "_x", d.first),
      prefs.getFloat(key + "_y", d.second)
    )
  }

  // ---------------------------------------------------------------------------
  // Constants
  // ---------------------------------------------------------------------------

  companion object {
    private const val TAG = "MCAuto"
    private const val PREFS = "mc_auto_prefs"
    private const val MINECRAFT_PACKAGE = "com.mojang.minecraftpe"
    private const val TARGET_EMAIL = "ovlinaov@gmail.com"
    private const val CHAT_COMMAND = "/addemail"

    private const val TAP_DURATION = 30L
    private const val AFTER_SEND_WAIT_MS = 1000L

    const val CHAT_ICON = "chat_icon"
    const val CHAT_INPUT = "chat_input"
    const val SEND_ARROW = "send_arrow"
    const val EMAIL_FIRST = "email_first"
    const val EMAIL_SECOND = "email_second"
    const val SUBMIT_BUTTON = "submit_button"

    private val DEFAULT_POINTS = mapOf(
      CHAT_ICON to Pair(0.50f, 0.045f),
      CHAT_INPUT to Pair(0.45f, 0.94f),
      SEND_ARROW to Pair(0.95f, 0.94f),
      EMAIL_FIRST to Pair(0.50f, 0.29f),
      EMAIL_SECOND to Pair(0.50f, 0.47f),
      SUBMIT_BUTTON to Pair(0.50f, 0.62f)
    )

    @Volatile
    var instance: MinecraftAutoService? = null

    fun isServiceEnabled(context: Context): Boolean = instance != null
  }
}
