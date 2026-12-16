package com.rangi.servers

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
  private val steps = ArrayList<Step>()
  private var runId = 0
  private var lastAutoStartMs = 0L
  private var emailSessionCompleted = false

  @Volatile
  var isRunning = false
    private set

  var onStatus: ((String) -> Unit)? = null

  private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    scheduleMinecraftCheck(150L)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return

    val eventPkg = event.packageName?.toString()
    val activePkg = rootInActiveWindow?.packageName?.toString()
    val currentPkg = activePkg ?: eventPkg

    // Stop immediately if user leaves Minecraft
    if (currentPkg != MINECRAFT_PACKAGE) {
      if (isRunning) {
        stop()
      }
      emailSessionCompleted = false
      return
    }

    if (!isRunning && !emailSessionCompleted) {
      scheduleMinecraftCheck(100L)
    }
  }

  private fun scheduleMinecraftCheck(delayMs: Long) {
    handler.postDelayed({
      if (isRunning || emailSessionCompleted) return@postDelayed
      val now = SystemClock.uptimeMillis()
      if (now - lastAutoStartMs < AUTO_START_COOLDOWN_MS) return@postDelayed
      if (isMinecraftPackageActive()) {
        lastAutoStartMs = now
        start()
      }
    }, delayMs)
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
    if (isRunning) return false
    if (!isMinecraftPackageActive()) {
      report("Not inside Minecraft")
      return false
    }

    runId++
    emailSessionCompleted = false
    steps.clear()
    isRunning = true

    buildCommandAndEmailCycle()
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
    emailSessionCompleted = false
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

  private fun collectScreenText(root: AccessibilityNodeInfo): String {
    val sb = StringBuilder()
    fun walk(node: AccessibilityNodeInfo?) {
      if (node == null) return
      node.text?.toString()?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
      node.contentDescription?.toString()?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
      for (i in 0 until node.childCount) {
        walk(node.getChild(i))
      }
    }
    walk(root)
    return sb.toString().lowercase()
  }

  // ---------------------------------------------------------------------------
  // Fast & sequential execution flow (without touching system clipboard)
  // ---------------------------------------------------------------------------

  private fun buildCommandAndEmailCycle() {
    steps.clear()
    // 1. Tap chat icon immediately upon entering
    steps.add(tapStep("open chat", 0L, CHAT_ICON))
    // 2. Wait 2 seconds, tap long chat bar and type /changemail directly
    steps.add(tapAndTypeStep("type command", AFTER_CHAT_OPEN_WAIT_MS, CHAT_INPUT, CHAT_COMMAND, 0))
    // 3. Tap send button
    steps.add(tapStep("send command", 250L, SEND_ARROW))
    // 4. Wait 1 second and verify the Set email dialog appeared
    steps.add(waitDialogStep("wait email dialog", AFTER_SEND_WAIT_MS))
    // 5. First field: tap and type email directly
    steps.add(tapAndTypeStep("first email field", 150L, EMAIL_FIRST, TARGET_EMAIL, 0))
    // 6. Second field: tap and type email directly
    steps.add(tapAndTypeStep("second email field", 350L, EMAIL_SECOND, TARGET_EMAIL, 1))
    // 7. Final button: tap Submit
    steps.add(tapStep("submit button", 350L, SUBMIT_BUTTON))
  }

  private fun runNext(id: Int) {
    if (id != runId) return
    if (!isMinecraftPackageActive()) {
      fail("Left Minecraft")
      return
    }
    if (steps.isEmpty()) {
      isRunning = false
      emailSessionCompleted = true
      report("Completed")
      return
    }
    val step = steps.removeAt(0)

    handler.postDelayed({
      if (id != runId) return@postDelayed
      if (!isMinecraftPackageActive()) {
        fail("Left Minecraft")
        return@postDelayed
      }
      try {
        step.action { ok ->
          if (id == runId) {
            if (ok) runNext(id) else fail("Stopped at: " + step.name)
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Step crashed: " + step.name, e)
        if (id == runId) fail("Crashed at: " + step.name)
      }
    }, step.delayMs)
  }

  private fun isMinecraftPackageActive(): Boolean {
    return rootInActiveWindow?.packageName?.toString() == MINECRAFT_PACKAGE
  }

  private fun fail(reason: String) {
    runId++
    steps.clear()
    isRunning = false
    report(reason)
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

  private fun tapStep(name: String, delayMs: Long, key: String): Step {
    return Step(name, delayMs) { done -> tapWithRetry(point(key), 2, done) }
  }

  private fun tapAndTypeStep(
    name: String,
    delayMs: Long,
    pointKey: String,
    text: String,
    fieldIndex: Int
  ): Step {
    return Step(name, delayMs) { done ->
      tapAt(point(pointKey)) {
        waitForInput(600L) { found ->
          if (found) {
            typeTextDirect(text, fieldIndex)
          }
          done(true)
        }
      }
    }
  }

  private fun waitDialogStep(name: String, delayMs: Long): Step {
    return Step(name, delayMs) { done ->
      val id = runId
      var attempts = 0

      fun checkDialog() {
        if (id != runId || !isMinecraftPackageActive()) return
        if (isEmailModalVisible() || findInputNodes().size >= 2) {
          done(true)
          return
        }
        if (attempts >= MAX_DIALOG_CHECKS) {
          done(true)
          return
        }
        attempts++
        tapAt(point(SEND_ARROW)) {
          handler.postDelayed({ checkDialog() }, 500L)
        }
      }

      checkDialog()
    }
  }

  private fun isEmailModalVisible(): Boolean {
    val root = rootInActiveWindow ?: return false
    val text = collectScreenText(root)
    return text.contains("set email") ||
      text.contains("enter your new email") ||
      text.contains("repeat your new email")
  }

  // ---------------------------------------------------------------------------
  // Gestures
  // ---------------------------------------------------------------------------

  private fun tapWithRetry(p: Pair<Float, Float>, attempts: Int, done: (Boolean) -> Unit) {
    if (!isMinecraftPackageActive()) {
      done(false)
      return
    }
    tapAt(p) { ok ->
      if (ok) {
        done(true)
      } else if (attempts > 1) {
        handler.postDelayed({ tapWithRetry(p, attempts - 1, done) }, 60L)
      } else {
        done(false)
      }
    }
  }

  private fun tapAt(p: Pair<Float, Float>, done: (Boolean) -> Unit) {
    if (!isMinecraftPackageActive()) {
      done(false)
      return
    }
    val size = screenSize()
    val path = Path()
    path.moveTo(size.first * p.first, size.second * p.second)
    val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_DURATION)
    val gesture = GestureDescription.Builder().addStroke(stroke).build()

    val callback = object : GestureResultCallback() {
      override fun onCompleted(gestureDescription: GestureDescription?) {
        done(true)
      }

      override fun onCancelled(gestureDescription: GestureDescription?) {
        done(false)
      }
    }

    val dispatched = dispatchGesture(gesture, callback, handler)
    if (!dispatched) done(false)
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
  // Direct text input (never writes to clipboard)
  // ---------------------------------------------------------------------------

  private fun waitForInput(timeoutMs: Long, callback: (Boolean) -> Unit) {
    val id = runId
    val end = SystemClock.uptimeMillis() + timeoutMs
    fun poll() {
      if (id != runId || !isMinecraftPackageActive()) return
      if (findInputNodes().isNotEmpty()) {
        callback(true)
      } else if (SystemClock.uptimeMillis() >= end) {
        callback(false)
      } else {
        handler.postDelayed({ poll() }, 40L)
      }
    }
    poll()
  }

  private fun typeTextDirect(text: String, fieldIndex: Int): Boolean {
    val nodes = findInputNodes()
    if (nodes.isEmpty()) return false

    val target: AccessibilityNodeInfo = if (nodes.size >= 2) {
      nodes[minOf(fieldIndex, nodes.size - 1)]
    } else {
      nodes[0]
    }

    val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
    val finalNode = if (nodes.size < 2 && fieldIndex > 0 && focused != null && focused.isEditable) {
      focused
    } else {
      target
    }

    return setNodeTextDirect(finalNode, text)
  }

  private fun findInputNodes(): List<AccessibilityNodeInfo> {
    val root = rootInActiveWindow ?: return emptyList()
    if (root.packageName?.toString() != MINECRAFT_PACKAGE) return emptyList()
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

  private fun setNodeTextDirect(node: AccessibilityNodeInfo, text: String): Boolean {
    node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
    val args = Bundle()
    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
    return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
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

    private const val TAP_DURATION = 35L
    private const val AUTO_START_COOLDOWN_MS = 1200L
    private const val AFTER_CHAT_OPEN_WAIT_MS = 2000L
    private const val AFTER_SEND_WAIT_MS = 1000L
    private const val MAX_DIALOG_CHECKS = 8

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
