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
    // Do not interrupt active sequence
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

  fun isInServer(): Boolean {
    val root = rootInActiveWindow ?: return true
    if (root.packageName?.toString() != MINECRAFT_PACKAGE) return false
    val text = collectAllText(root).lowercase()
    val isMainMenu =
      text.contains("dressing room") ||
      text.contains("marketplace") ||
      text.contains("achievements") ||
      (text.contains("play") && text.contains("settings") && !text.contains("chat"))
    return !isMainMenu
  }

  fun start(): Boolean {
    if (!isInServer()) {
      return false
    }
    if (isRunning) {
      stop()
    }

    runId++
    steps.clear()
    isRunning = true

    buildCompleteSteps()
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
    // Kept for compatibility; clipboard is never used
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
  // Step-by-step sequence:
  // open chat -> wait 1s -> write /addemail (no keyboard/clipboard) -> wait 1s -> send -> wait 1.5s -> email flow
  // ---------------------------------------------------------------------------

  private fun buildCompleteSteps() {
    steps.clear()

    // 1. Open chat -> wait 1s
    steps.add(tapStep("open chat", 100L, CHAT_ICON))
    steps.add(waitStep("wait 1s after opening chat", ONE_SECOND_MS))

    // 2. Write /addemail directly (no clipboard, dismiss keyboard) -> wait 1s
    steps.add(
      Step("write /addemail", 120L) { done ->
        fillFieldDirectly(fieldIndex = 0, text = CHAT_COMMAND, fallbackKey = CHAT_INPUT) {
          dismissKeyboardSafely()
          done()
        }
      }
    )
    steps.add(waitStep("wait 1s after writing /addemail", ONE_SECOND_MS))

    // 3. Tap send button (->) -> wait 1.5s for email dialog
    steps.add(tapStep("tap send button", 150L, SEND_ARROW))
    steps.add(waitStep("wait 1.5s for email dialog", STEP_PAUSE_MS))

    // 4. First email box -> hide keyboard -> wait 1.5s
    steps.add(
      Step("fill first email box", 150L) { done ->
        fillFieldDirectly(fieldIndex = 0, text = TARGET_EMAIL, fallbackKey = EMAIL_FIRST) {
          dismissKeyboardSafely()
          done()
        }
      }
    )
    steps.add(waitStep("wait 1.5s after first email", STEP_PAUSE_MS))

    // 5. Second email box -> hide keyboard -> wait 1.5s
    steps.add(
      Step("tap and fill second email box", 150L) { done ->
        tapAt(point(EMAIL_SECOND)) {
          handler.postDelayed({
            val editables = findMinecraftEditableNodes()
            val targetNode = if (editables.size >= 2) {
              editables[1]
            } else if (editables.isNotEmpty()) {
              editables[0]
            } else {
              null
            }
            if (targetNode != null) {
              setNodeText(targetNode, TARGET_EMAIL)
            }
            dismissKeyboardSafely()
            done()
          }, 200L)
        }
      }
    )
    steps.add(waitStep("wait 1.5s after second email", STEP_PAUSE_MS))

    // 6. Final Submit button -> wait 1.5s
    steps.add(tapStep("tap final submit", 150L, SUBMIT_BUTTON))
    steps.add(waitStep("wait 1.5s after submit", STEP_PAUSE_MS))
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
  // Step helpers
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

  private fun fillFieldDirectly(
    fieldIndex: Int,
    text: String,
    fallbackKey: String,
    done: () -> Unit
  ) {
    val editables = findMinecraftEditableNodes()
    if (editables.isNotEmpty()) {
      val idx = if (editables.size >= 2) {
        minOf(fieldIndex, editables.size - 1)
      } else {
        0
      }
      val ok = setNodeText(editables[idx], text)
      if (ok) {
        handler.postDelayed({ done() }, 180L)
        return
      }
    }
    tapAt(point(fallbackKey)) {
      handler.postDelayed({
        val retryNodes = findMinecraftEditableNodes()
        if (retryNodes.isNotEmpty()) {
          val idx = minOf(fieldIndex, retryNodes.size - 1)
          setNodeText(retryNodes[idx], text)
        }
        done()
      }, 200L)
    }
  }

  private fun dismissKeyboardSafely() {
    handler.postDelayed({
      try {
        performGlobalAction(GLOBAL_ACTION_BACK)
      } catch (_: Exception) {
      }
    }, 180L)
  }

  // ---------------------------------------------------------------------------
  // Minecraft-only node helpers (never touches overlay or clipboard)
  // ---------------------------------------------------------------------------

  private fun collectAllText(node: AccessibilityNodeInfo): String {
    val sb = StringBuilder()
    val t = node.text?.toString()
    val d = node.contentDescription?.toString()
    if (!t.isNullOrBlank()) sb.append(t).append(' ')
    if (!d.isNullOrBlank()) sb.append(d).append(' ')
    for (i in 0 until node.childCount) {
      val child = node.getChild(i) ?: continue
      sb.append(collectAllText(child)).append(' ')
    }
    return sb.toString()
  }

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
  // Touch gesture dispatch
  // ---------------------------------------------------------------------------

  private fun tapAt(p: Pair<Float, Float>, done: () -> Unit) {
    val size = screenSize()
    val x = (size.first * p.first).coerceIn(1f, (size.first - 1f).coerceAtLeast(1f))
    val y = (size.second * p.second).coerceIn(1f, (size.second - 1f).coerceAtLeast(1f))

    val path = Path()
    path.moveTo(x, y)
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
    if (!dispatched) {
      Log.w(TAG, "dispatchGesture returned false at ($x, $y)")
      done()
    }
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

    private const val TAP_DURATION = 55L
    private const val ONE_SECOND_MS = 1000L
    private const val STEP_PAUSE_MS = 1500L

    const val CHAT_ICON = "chat_icon"
    const val CHAT_INPUT = "chat_input"
    const val SEND_ARROW = "send_arrow"
    const val EMAIL_FIRST = "email_first"
    const val EMAIL_SECOND = "email_second"
    const val SUBMIT_BUTTON = "submit_button"

    private val DEFAULT_POINTS = mapOf(
      CHAT_ICON to Pair(0.50f, 0.03f),
      CHAT_INPUT to Pair(0.45f, 0.935f),
      SEND_ARROW to Pair(0.955f, 0.935f),
      EMAIL_FIRST to Pair(0.50f, 0.34f),
      EMAIL_SECOND to Pair(0.50f, 0.56f),
      SUBMIT_BUTTON to Pair(0.50f, 0.72f)
    )

    @Volatile
    var instance: MinecraftAutoService? = null

    fun isServiceEnabled(context: Context): Boolean = instance != null
  }
}
