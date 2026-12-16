package com.rangi.servers

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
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
    val action: (done: (Boolean) -> Unit) -> Unit
  )

  private val handler = Handler(Looper.getMainLooper())
  private val steps = ArrayDeque<Step>()
  private var runId = 0

  @Volatile
  var isRunning = false
    private set

  /** Optional status callback, always invoked on the main thread. */
  var onStatus: ((String) -> Unit)? = null

  private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

  // ---------------------------------------------------------------------------
  // Lifecycle
  // ---------------------------------------------------------------------------

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

  override fun onInterrupt() {}

  @SuppressLint("NewApi")
  override fun onCreateInputMethod(): AccessibilityService.InputMethod {
    return AccessibilityService.InputMethod(this)
  }

  override fun onDestroy() {
    stop()
    if (instance === this) instance = null
    super.onDestroy()
  }

  // ---------------------------------------------------------------------------
  // Public API
  // ---------------------------------------------------------------------------

  /** Starts the full sequence. Returns false if it could not start. */
  fun start(): Boolean {
    if (isRunning) return false
    val activePackage = rootInActiveWindow?.packageName?.toString()
    if (activePackage != MINECRAFT_PACKAGE) {
      report("Minecraft is not in the foreground")
      return false
    }

    runId++
    steps.clear()
    isRunning = true

    steps.addLast(tapStep("open chat", 0L, CHAT_ICON))
    steps.addLast(tapStep("focus chat input", DELAY_AFTER_TAP, CHAT_INPUT))
    steps.addLast(typeStep("type command", DELAY_BEFORE_TYPE, CHAT_COMMAND))
    steps.addLast(tapStep("send command", DELAY_AFTER_TYPE, SEND_ARROW))
    steps.addLast(tapStep("focus first email field", DELAY_DIALOG_OPEN, EMAIL_FIRST))
    steps.addLast(typeStep("type first email", DELAY_BEFORE_TYPE, TARGET_EMAIL))
    steps.addLast(tapStep("focus second email field", DELAY_AFTER_TYPE, EMAIL_SECOND))
    steps.addLast(typeStep("type second email", DELAY_BEFORE_TYPE, TARGET_EMAIL))

    report("Started")
    runNext(runId)
    return true
  }

  /** Cancels the running sequence immediately. */
  fun stop() {
    runId++
    handler.removeCallbacksAndMessages(null)
    steps.clear()
    isRunning = false
  }

  /** Saves a calibrated position. Values are fractions of screen size (0.0 to 1.0). */
  fun setPoint(key: String, xFraction: Float, yFraction: Float) {
    prefs.edit()
      .putFloat("${key}_x", xFraction)
      .putFloat("${key}_y", yFraction)
      .apply()
  }

  /** Restores all default positions. */
  fun resetPoints() {
    prefs.edit().clear().apply()
  }

  // ---------------------------------------------------------------------------
  // Sequence engine
  // ---------------------------------------------------------------------------

  private fun runNext(id: Int) {
    if (id != runId) return
    val step = steps.removeFirstOrNull()
    if (step == null) {
      isRunning = false
      report("Finished. Tap Submit manually.")
      return
    }

    handler.postDelayed({
      if (id != runId) return@postDelayed
      try {
        step.action { ok ->
          if (id == runId) {
            if (ok) {
              runNext(id)
            } else {
              fail("Step failed: ${step.name}")
            }
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Step crashed: ${step.name}", e)
        if (id == runId) fail("Step crashed: ${step.name}")
      }
    }, step.delayMs)
  }

  private fun fail(reason: String) {
    runId++
    steps.clear()
    isRunning = false
    report(reason)
  }

  private fun report(message: String) {
    Log.i(TAG, message)
    handler.post { onStatus?.invoke(message) }
  }

  private fun tapStep(name: String, delayMs: Long, key: String) =
    Step(name, delayMs) { done -> tapWithRetry(point(key), 2, done) }

  private fun typeStep(name: String, delayMs: Long, text: String) =
    Step(name, delayMs) { done -> done(typeText(text)) }

  // ---------------------------------------------------------------------------
  // Gestures
  // ---------------------------------------------------------------------------

  private fun tapWithRetry(p: Pair<Float, Float>, attempts: Int, done: (Boolean) -> Unit) {
    tapAt(p) { ok ->
      if (ok) {
        done(true)
      } else if (attempts > 1) {
        handler.postDelayed({ tapWithRetry(p, attempts - 1, done) }, 150L)
      } else {
        done(false)
      }
    }
  }

  private fun tapAt(p: Pair<Float, Float>, done: (Boolean) -> Unit) {
    val (w, h) = screenSize()
    val path = Path().apply { moveTo(w * p.first, h * p.second) }
    val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_DURATION)
    val gesture = GestureDescription.Builder().addStroke(stroke).build()

    val dispatched = dispatchGesture(
      gesture,
      object : GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) = done(true)
        override fun onCancelled(gestureDescription: GestureDescription?) = done(false)
      },
      handler
    )
    if (!dispatched) done(false)
  }

  private fun screenSize(): Pair<Float, Float> {
    val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val bounds = wm.currentWindowMetrics.bounds
      bounds.width().toFloat() to bounds.height().toFloat()
    } else {
      val m = DisplayMetrics()
      @Suppress("DEPRECATION")
      wm.defaultDisplay.getRealMetrics(m)
      m.widthPixels.toFloat() to m.heightPixels.toFloat()
    }
  }

  private fun point(key: String): Pair<Float, Float> {
    val d = DEFAULT_POINTS.getValue(key)
    return prefs.getFloat("${key}_x", d.first) to prefs.getFloat("${key}_y", d.second)
  }

  // ---------------------------------------------------------------------------
  // Text input: input connection, then node set text, then clipboard paste
  // ---------------------------------------------------------------------------

  private fun typeText(text: String): Boolean {
    if (commitViaInputConnection(text)) return true

    val node = findInputNode()
    if (node != null && setNodeText(node, text)) return true

    copyToClipboard(text)
    Log.w(TAG, "No usable input target. Text was copied to the clipboard.")
    return false
  }

  @SuppressLint("NewApi")
  private fun commitViaInputConnection(text: String): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    return try {
      val connection = inputMethod?.currentInputConnection ?: return false
      connection.deleteSurroundingText(MAX_CLEAR, MAX_CLEAR)
      connection.commitText(text, 1, null)
      true
    } catch (e: Exception) {
      Log.w(TAG, "Input connection failed", e)
      false
    }
  }

  private fun findInputNode(): AccessibilityNodeInfo? {
    val root = rootInActiveWindow ?: return null
    return root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root)
  }

  private fun findEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    if (node.isEditable) return node
    for (i in 0 until node.childCount) {
      val child = node.getChild(i) ?: continue
      val found = findEditable(child)
      if (found != null) return found
    }
    return null
  }

  private fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
    node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
    val args = Bundle().apply {
      putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
    }
    if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true

    copyToClipboard(text)
    return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
  }

  private fun copyToClipboard(text: String) {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("mc_auto", text))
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

    // Timings in milliseconds. Do not go much lower than these values.
    private const val TAP_DURATION = 50L
    private const val DELAY_AFTER_TAP = 350L
    private const val DELAY_BEFORE_TYPE = 300L
    private const val DELAY_AFTER_TYPE = 250L
    private const val DELAY_DIALOG_OPEN = 1000L
    private const val MAX_CLEAR = 200

    // Position keys
    const val CHAT_ICON = "chat_icon"
    const val CHAT_INPUT = "chat_input"
    const val SEND_ARROW = "send_arrow"
    const val EMAIL_FIRST = "email_first"
    const val EMAIL_SECOND = "email_second"

    // Default positions as fractions of screen width and height (x to y)
    private val DEFAULT_POINTS = mapOf(
      CHAT_ICON to (0.50f to 0.045f),
      CHAT_INPUT to (0.45f to 0.90f),
      SEND_ARROW to (0.94f to 0.90f),
      EMAIL_FIRST to (0.50f to 0.34f),
      EMAIL_SECOND to (0.50f to 0.56f)
    )

    @Volatile
    var instance: MinecraftAutoService? = null

    fun isServiceEnabled(context: Context): Boolean = instance != null
  }
}
