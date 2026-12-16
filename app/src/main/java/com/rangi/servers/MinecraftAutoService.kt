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
  private var lastCycleStartMs = 0L

  @Volatile
  var isRunning = false
    private set

  var onStatus: ((String) -> Unit)? = null

  private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

  private val loopWatcher = object : Runnable {
    override fun run() {
      if (isInServerOrWorld()) {
        if (!isRunning) {
          val now = SystemClock.uptimeMillis()
          if (now - lastCycleStartMs >= CYCLE_RESTART_GAP_MS) {
            start()
          }
        }
      } else if (isRunning) {
        stop()
      }
      handler.postDelayed(this, WATCH_INTERVAL_MS)
    }
  }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    handler.removeCallbacks(loopWatcher)
    handler.post(loopWatcher)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return

    val eventPkg = event.packageName?.toString()
    val activePkg = rootInActiveWindow?.packageName?.toString()
    val currentPkg = activePkg ?: eventPkg

    if (currentPkg != MINECRAFT_PACKAGE) {
      if (isRunning) {
        stop()
      }
      return
    }

    if (!isRunning && isInServerOrWorld()) {
      val now = SystemClock.uptimeMillis()
      if (now - lastCycleStartMs >= CYCLE_RESTART_GAP_MS) {
        start()
      }
    }
  }

  override fun onInterrupt() {
    stop()
  }

  override fun onDestroy() {
    stop()
    handler.removeCallbacks(loopWatcher)
    if (instance === this) instance = null
    super.onDestroy()
  }

  // ---------------------------------------------------------------------------
  // Public API
  // ---------------------------------------------------------------------------

  fun start(): Boolean {
    if (isRunning) return false
    if (!isInServerOrWorld()) {
      report("Waiting for server entry")
      return false
    }

    runId++
    lastCycleStartMs = SystemClock.uptimeMillis()
    steps.clear()
    isRunning = true

    buildContinuousServerSteps()
    report("Running in server")
    runNext(runId)
    return true
  }

  fun stop() {
    runId++
    handler.removeCallbacksAndMessages(null)
    steps.clear()
    isRunning = false
    if (instance === this) {
      handler.postDelayed(loopWatcher, WATCH_INTERVAL_MS)
    }
  }

  fun resetEmailLock() {
    lastCycleStartMs = 0L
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
  // Server / world gameplay detection
  // ---------------------------------------------------------------------------

  private fun isInServerOrWorld(): Boolean {
    val root = rootInActiveWindow ?: return false
    val pkg = root.packageName?.toString() ?: return false
    if (pkg != MINECRAFT_PACKAGE) return false

    val summary = collectScreenText(root)
    val excludedMenus = listOf(
      "settings", "talkback", "accessibility", "play", "marketplace",
      "dressing room", "profile", "achievements", "resume game",
      "save & quit", "options", "video", "audio", "controller", "keyboard"
    )
    return excludedMenus.none { summary.contains(it) }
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
  // Continuous workflow (hides soft keyboard, fills both fields, clicks Submit)
  // ---------------------------------------------------------------------------

  private fun buildContinuousServerSteps() {
    steps.clear()

    // 1. Tap chat icon on server entry
    steps.add(tapStep("open chat", 0L, CHAT_ICON))

    // 2. Wait 2 seconds, set /changemail directly and keep soft keyboard hidden
    steps.add(
      setTextWithoutKeyboardStep(
        name = "set command",
        delayMs = AFTER_CHAT_OPEN_WAIT_MS,
        pointKey = CHAT_INPUT,
        text = CHAT_COMMAND,
        fieldIndex = 0
      )
    )

    // 3. Send command and retry until Set email dialog appears
    steps.add(sendUntilEmailDialogStep("send command and wait dialog", 200L))

    // 4. First email field: set email directly and hide keyboard
    steps.add(
      setTextWithoutKeyboardStep(
        name = "fill first email",
        delayMs = 150L,
        pointKey = EMAIL_FIRST,
        text = TARGET_EMAIL,
        fieldIndex = 0
      )
    )

    // 5. Second email field: move to second field, set email directly, hide keyboard
    steps.add(
      setTextWithoutKeyboardStep(
        name = "fill second email",
        delayMs = 250L,
        pointKey = EMAIL_SECOND,
        text = TARGET_EMAIL,
        fieldIndex = 1
      )
    )

    // 6. Final Submit button: click and complete task
    steps.add(tapSubmitStep("tap submit", 250L))
  }

  private fun runNext(id: Int) {
    if (id != runId) return
    if (!isMinecraftPackageActive()) {
      fail("Left Minecraft")
      return
    }
    if (steps.isEmpty()) {
      isRunning = false
      lastCycleStartMs = SystemClock.uptimeMillis()
      report("Task finished, continuing loop")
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
            if (ok) {
              runNext(id)
            } else {
              isRunning = false
              lastCycleStartMs = 0L
              start()
            }
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Step error: " + step.name, e)
        if (id == runId) {
          isRunning = false
          lastCycleStartMs = 0L
          start()
        }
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

  private fun hideSoftKeyboardIfVisible() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      try {
        performGlobalAction(GLOBAL_ACTION_HIDE_SOFT_KEYBOARD)
      } catch (_: Exception) {
      }
    }
  }

  private fun tapStep(name: String, delayMs: Long, key: String): Step {
    return Step(name, delayMs) { done ->
      tapWithRetry(point(key), 3) { _ ->
        hideSoftKeyboardIfVisible()
        done(true)
      }
    }
  }

  private fun setTextWithoutKeyboardStep(
    name: String,
    delayMs: Long,
    pointKey: String,
    text: String,
    fieldIndex: Int
  ): Step {
    return Step(name, delayMs) { done ->
      val setOk = setTextDirect(text, fieldIndex)
      if (!setOk) {
        tapAt(point(pointKey)) {
          handler.postDelayed({
            if (!isMinecraftPackageActive()) {
              done(false)
              return@postDelayed
            }
            setTextDirect(text, fieldIndex)
            hideSoftKeyboardIfVisible()
            done(true)
          }, 120L)
        }
      } else {
        hideSoftKeyboardIfVisible()
        done(true)
      }
    }
  }

  private fun sendUntilEmailDialogStep(name: String, delayMs: Long): Step {
    return Step(name, delayMs) { done ->
      val id = runId
      var attempts = 0

      fun attemptSend() {
        if (id != runId || !isMinecraftPackageActive()) return
        if (isEmailModalVisible() || findEditableNodes().size >= 2) {
          hideSoftKeyboardIfVisible()
          done(true)
          return
        }
        if (attempts >= MAX_SEND_ATTEMPTS) {
          done(false)
          return
        }
        attempts++

        val editables = findEditableNodes()
        if (editables.size == 1 && !isEmailModalVisible()) {
          val currentVal = editables[0].text?.toString().orEmpty()
          if (currentVal != CHAT_COMMAND) {
            setNodeTextDirect(editables[0], CHAT_COMMAND)
          }
        }

        tapAt(point(SEND_ARROW)) {
          hideSoftKeyboardIfVisible()
          handler.postDelayed({
            if (id != runId || !isMinecraftPackageActive()) return@postDelayed
            if (isEmailModalVisible() || findEditableNodes().size >= 2) {
              hideSoftKeyboardIfVisible()
              done(true)
            } else {
              attemptSend()
            }
          }, SEND_RETRY_DELAY_MS)
        }
      }

      attemptSend()
    }
  }

  private fun tapSubmitStep(name: String, delayMs: Long): Step {
    return Step(name, delayMs) { done ->
      hideSoftKeyboardIfVisible()
      val submitNode = findSubmitNode()
      if (submitNode != null) {
        submitNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
      }
      tapWithRetry(point(SUBMIT_BUTTON), 3) { _ ->
        hideSoftKeyboardIfVisible()
        done(true)
      }
    }
  }

  private fun isEmailModalVisible(): Boolean {
    val root = rootInActiveWindow ?: return false
    val text = collectScreenText(root)
    return text.contains("set email") ||
      text.contains("enter your new email") ||
      text.contains("repeat your new email") ||
      text.contains("submit")
  }

  private fun findSubmitNode(): AccessibilityNodeInfo? {
    val root = rootInActiveWindow ?: return null
    var match: AccessibilityNodeInfo? = null
    fun walk(node: AccessibilityNodeInfo?) {
      if (node == null || match != null) return
      val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "").trim().lowercase()
      if (label == "submit") {
        match = node
        return
      }
      for (i in 0 until node.childCount) {
        walk(node.getChild(i))
      }
    }
    walk(root)
    return match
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
        handler.postDelayed({ tapWithRetry(p, attempts - 1, done) }, 45L)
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
  // Direct text injection
  // ---------------------------------------------------------------------------

  private fun setTextDirect(text: String, fieldIndex: Int): Boolean {
    val nodes = findEditableNodes()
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

  private fun findEditableNodes(): List<AccessibilityNodeInfo> {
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

    private const val TAP_DURATION = 25L
    private const val WATCH_INTERVAL_MS = 350L
    private const val CYCLE_RESTART_GAP_MS = 600L
    private const val AFTER_CHAT_OPEN_WAIT_MS = 2000L
    private const val SEND_RETRY_DELAY_MS = 450L
    private const val MAX_SEND_ATTEMPTS = 14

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
