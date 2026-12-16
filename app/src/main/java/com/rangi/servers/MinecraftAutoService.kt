package com.rangi.servers

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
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
import android.widget.Toast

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
    if (event == null || isRunning) return
    val pkg = event.packageName?.toString() ?: rootInActiveWindow?.packageName?.toString()
    if (pkg != MINECRAFT_PACKAGE) return

    val now = SystemClock.uptimeMillis()
    if (now - lastAutoStartMs < AUTO_START_COOLDOWN_MS) return

    if (isGameplayScreen()) {
      lastAutoStartMs = now
      handler.postDelayed({
        if (!isRunning && isGameplayScreen()) {
          start()
        }
      }, 450L)
    }
  }

  override fun onInterrupt() {}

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
    val activePackage = rootInActiveWindow?.packageName?.toString()
    if (activePackage != MINECRAFT_PACKAGE) {
      report("Minecraft is not in the foreground")
      return false
    }

    runId++
    steps.clear()
    isRunning = true

    steps.add(tapStep("open chat", 0L, CHAT_ICON))
    steps.add(tapUntilInputStep("focus chat input", 120L, CHAT_INPUT, 3))
    steps.add(typeStep("type command", 40L, CHAT_COMMAND, 0))
    steps.add(tapStep("send command", 80L, SEND_ARROW))
    steps.add(waitChatClosedStep("wait for dialog", 100L))
    steps.add(tapUntilInputStep("focus first email field", 220L, EMAIL_FIRST, 8))
    steps.add(typeStep("type first email", 40L, TARGET_EMAIL, 0))
    steps.add(tapUntilInputStep("focus second email field", 80L, EMAIL_SECOND, 3))
    steps.add(typeStep("type second email", 80L, TARGET_EMAIL, 1))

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
  // Screen detection
  // ---------------------------------------------------------------------------

  private fun isGameplayScreen(): Boolean {
    val root = rootInActiveWindow ?: return false
    if (root.packageName?.toString() != MINECRAFT_PACKAGE) return false
    val joined = collectScreenTexts(root).joinToString(" ").lowercase()
    val blockedMenus = listOf(
      "play", "settings", "marketplace", "dressing room", "profile",
      "achievements", "resume game", "save & quit", "options", "video", "audio"
    )
    return blockedMenus.none { joined.contains(it) }
  }

  private fun collectScreenTexts(node: AccessibilityNodeInfo): List<String> {
    val out = ArrayList<String>()
    fun walk(n: AccessibilityNodeInfo?) {
      if (n == null) return
      n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
      n.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
      for (i in 0 until n.childCount) {
        walk(n.getChild(i))
      }
    }
    walk(node)
    return out
  }

  // ---------------------------------------------------------------------------
  // Sequence engine
  // ---------------------------------------------------------------------------

  private fun runNext(id: Int) {
    if (id != runId) return
    if (steps.isEmpty()) {
      isRunning = false
      report("Finished. Tap Submit")
      return
    }
    val step = steps.removeAt(0)

    handler.postDelayed({
      if (id != runId) return@postDelayed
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
      Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }
  }

  // ---------------------------------------------------------------------------
  // Step builders
  // ---------------------------------------------------------------------------

  private fun tapStep(name: String, delayMs: Long, key: String): Step {
    return Step(name, delayMs) { done -> tapWithRetry(point(key), 2, done) }
  }

  private fun tapUntilInputStep(name: String, delayMs: Long, key: String, attempts: Int): Step {
    return Step(name, delayMs) { done -> tapUntilInput(point(key), attempts, done) }
  }

  private fun typeStep(name: String, delayMs: Long, text: String, fieldIndex: Int): Step {
    return Step(name, delayMs) { done ->
      waitForInput(1400L) { found ->
        if (!found) {
          copyToClipboard(text)
          done(false)
        } else {
          done(typeText(text, fieldIndex))
        }
      }
    }
  }

  private fun waitChatClosedStep(name: String, delayMs: Long): Step {
    return Step(name, delayMs) { done ->
      val id = runId
      val end = SystemClock.uptimeMillis() + 2800L
      fun poll() {
        if (id != runId) return
        if (findInputNodes().isEmpty() || SystemClock.uptimeMillis() >= end) {
          done(true)
        } else {
          handler.postDelayed({ poll() }, 50L)
        }
      }
      poll()
    }
  }

  // ---------------------------------------------------------------------------
  // Gestures
  // ---------------------------------------------------------------------------

  private fun tapWithRetry(p: Pair<Float, Float>, attempts: Int, done: (Boolean) -> Unit) {
    tapAt(p) { ok ->
      if (ok) {
        done(true)
      } else if (attempts > 1) {
        handler.postDelayed({ tapWithRetry(p, attempts - 1, done) }, 90L)
      } else {
        done(false)
      }
    }
  }

  private fun tapUntilInput(p: Pair<Float, Float>, attempts: Int, done: (Boolean) -> Unit) {
    val id = runId
    tapAt(p) { _ ->
      waitForInput(650L) { found ->
        if (id == runId) {
          if (found) {
            done(true)
          } else if (attempts > 1) {
            handler.postDelayed({ tapUntilInput(p, attempts - 1, done) }, 160L)
          } else {
            done(false)
          }
        }
      }
    }
  }

  private fun tapAt(p: Pair<Float, Float>, done: (Boolean) -> Unit) {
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
  // Text input
  // ---------------------------------------------------------------------------

  private fun waitForInput(timeoutMs: Long, callback: (Boolean) -> Unit) {
    val id = runId
    val end = SystemClock.uptimeMillis() + timeoutMs
    fun poll() {
      if (id != runId) return
      if (findInputNodes().isNotEmpty()) {
        callback(true)
      } else if (SystemClock.uptimeMillis() >= end) {
        callback(false)
      } else {
        handler.postDelayed({ poll() }, 50L)
      }
    }
    poll()
  }

  private fun typeText(text: String, fieldIndex: Int): Boolean {
    val nodes = findInputNodes()
    if (nodes.isEmpty()) {
      copyToClipboard(text)
      return false
    }

    val target: AccessibilityNodeInfo = if (nodes.size >= 2) {
      nodes[minOf(fieldIndex, nodes.size - 1)]
    } else {
      nodes[0]
    }

    val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
    val finalNode = if (nodes.size < 2 && fieldIndex > 0 && focused != null) focused else target

    return setNodeText(finalNode, text)
  }

  private fun findInputNodes(): List<AccessibilityNodeInfo> {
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

    private const val TAP_DURATION = 40L
    private const val AUTO_START_COOLDOWN_MS = 6000L

    const val CHAT_ICON = "chat_icon"
    const val CHAT_INPUT = "chat_input"
    const val SEND_ARROW = "send_arrow"
    const val EMAIL_FIRST = "email_first"
    const val EMAIL_SECOND = "email_second"

    private val DEFAULT_POINTS = mapOf(
      CHAT_ICON to Pair(0.50f, 0.045f),
      CHAT_INPUT to Pair(0.45f, 0.90f),
      SEND_ARROW to Pair(0.94f, 0.90f),
      EMAIL_FIRST to Pair(0.50f, 0.34f),
      EMAIL_SECOND to Pair(0.50f, 0.56f)
    )

    @Volatile
    var instance: MinecraftAutoService? = null

    fun isServiceEnabled(context: Context): Boolean = instance != null
  }
}
