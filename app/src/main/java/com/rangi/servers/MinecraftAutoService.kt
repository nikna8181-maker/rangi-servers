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

    if (currentPkg != MINECRAFT_PACKAGE && isRunning) {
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

    buildNodeFirstSteps()
    report("Started")
    runNext(runId)
    return true
  }

  fun stop() {
    runId++
    handler.removeCallbacksAndMessages(null)
    steps.clear()
    isRunning = false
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
  // Sequence: open chat -> set /changemail -> send -> wait 1s -> email1 -> email2 -> submit
  // ---------------------------------------------------------------------------

  private fun buildNodeFirstSteps() {
    steps.clear()

    // 1. Open chat via node or fallback point
    steps.add(
      clickNodeOrPointStep(
        name = "open chat",
        delayMs = 0L,
        keywords = listOf("chat", "message", "чат"),
        fallbackKey = CHAT_ICON
      )
    )

    // 2. Fill command in editable node or fallback point
    steps.add(
      fillFieldStep(
        name = "set command",
        delayMs = 300L,
        fieldIndex = 0,
        text = CHAT_COMMAND,
        fallbackKey = CHAT_INPUT
      )
    )

    // 3. Send command via send node or fallback point, then wait 1 second
    steps.add(
      clickNodeOrPointStep(
        name = "send command",
        delayMs = 250L,
        keywords = listOf("send", "submit", "отправить"),
        fallbackKey = SEND_ARROW
      )
    )
    steps.add(waitStep("wait email dialog", AFTER_SEND_WAIT_MS))

    // 4. First email field: node first, fallback point second
    steps.add(
      fillFieldStep(
        name = "first email field",
        delayMs = 150L,
        fieldIndex = 0,
        text = TARGET_EMAIL,
        fallbackKey = EMAIL_FIRST
      )
    )

    // 5. Second email field: node first, fallback point second
    steps.add(
      fillFieldStep(
        name = "second email field",
        delayMs = 250L,
        fieldIndex = 1,
        text = TARGET_EMAIL,
        fallbackKey = EMAIL_SECOND
      )
    )

    // 6. Final Submit button: node first, fallback point second
    steps.add(
      clickNodeOrPointStep(
        name = "final submit",
        delayMs = 250L,
        keywords = listOf("submit", "ok", "confirm", "done"),
        fallbackKey = SUBMIT_BUTTON
      )
    )
  }

  private fun runNext(id: Int) {
    if (id != runId) return
    if (steps.isEmpty()) {
      isRunning = false
      report("Done")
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
  // Node-first step builders with coordinate fallback
  // ---------------------------------------------------------------------------

  private fun waitStep(name: String, delayMs: Long): Step {
    return Step(name, delayMs) { done ->
      done()
    }
  }

  private fun clickNodeOrPointStep(
    name: String,
    delayMs: Long,
    keywords: List<String>,
    fallbackKey: String
  ): Step {
    return Step(name, delayMs) { done ->
      val node = findMatchingClickableNode(keywords)
      if (node != null && clickNode(node)) {
        done()
        return@Step
      }
      tapAt(point(fallbackKey)) {
        done()
      }
    }
  }

  private fun fillFieldStep(
    name: String,
    delayMs: Long,
    fieldIndex: Int,
    text: String,
    fallbackKey: String
  ): Step {
    return Step(name, delayMs) { done ->
      val editables = findEditableNodes()
      if (editables.isNotEmpty()) {
        val target = if (editables.size >= 2) {
          editables[minOf(fieldIndex, editables.size - 1)]
        } else {
          editables[0]
        }
        if (setNodeText(target, text)) {
          done()
          return@Step
        }
      }

      // Fallback to coordinate tap if editable node was not directly set
      tapAt(point(fallbackKey)) {
        handler.postDelayed({
          val afterTapEditables = findEditableNodes()
          if (afterTapEditables.isNotEmpty()) {
            val idx = if (afterTapEditables.size >= 2) {
              minOf(fieldIndex, afterTapEditables.size - 1)
            } else {
              0
            }
            setNodeText(afterTapEditables[idx], text)
          }
          done()
        }, 120L)
      }
    }
  }

  // ---------------------------------------------------------------------------
  // AccessibilityNodeInfo helpers
  // ---------------------------------------------------------------------------

  private fun findMatchingClickableNode(keywords: List<String>): AccessibilityNodeInfo? {
    val root = rootInActiveWindow ?: return null
    val lowerKeywords = keywords.map { it.lowercase() }
    var matched: AccessibilityNodeInfo? = null

    fun walk(node: AccessibilityNodeInfo?) {
      if (node == null || matched != null) return
      val label = ((node.text?.toString() ?: "") + " " + (node.contentDescription?.toString() ?: ""))
        .trim()
        .lowercase()
      if (label.isNotEmpty() && lowerKeywords.any { label.contains(it) }) {
        matched = node
        return
      }
      for (i in 0 until node.childCount) {
        walk(node.getChild(i))
      }
    }

    walk(root)
    return matched
  }

  private fun clickNode(node: AccessibilityNodeInfo): Boolean {
    var current: AccessibilityNodeInfo? = node
    while (current != null) {
      if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
        return true
      }
      current = current.parent
    }
    return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
  }

  private fun findEditableNodes(): List<AccessibilityNodeInfo> {
    val root = rootInActiveWindow ?: return emptyList()
    val result = ArrayList<AccessibilityNodeInfo>()
    collectEditable(root, result)
    if (result.isEmpty()) {
      val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
      if (focused != null && focused.isEditable) result.add(focused)
    }
    return result
  }

  private fun collectEditable(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
    if (node.isEditable) out.add(node)
    for (i in 0 until node.childCount) {
      val child = node.getChild(i) ?: continue
      collectEditable(child, out)
    }
  }

  private fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
    node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
    val args = Bundle()
    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
    return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
  }

  // ---------------------------------------------------------------------------
  // Coordinate fallback gestures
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
    private const val CHAT_COMMAND = "/changemail"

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
