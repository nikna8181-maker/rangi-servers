package com.rangi.servers

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class MinecraftAutoService : AccessibilityService() {

  private val handler = Handler(Looper.getMainLooper())
  private val minecraftPackage = "com.mojang.minecraftpe"
  private val emailText = "ovlinaov@gmail.com"
  private val emailCommand = "/changemail"

  private var isStepRunning = false
  private var emailFilledOnce = false
  private var lastOpenChatMs = 0L
  private var lastSendCommandMs = 0L

  private val watcherRunnable = object : Runnable {
    override fun run() {
      runOrderedFlow()
      handler.postDelayed(this, 2400L)
    }
  }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    handler.postDelayed(watcherRunnable, 1200L)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return
    val pkg = event.packageName?.toString() ?: return
    if (pkg != minecraftPackage) return
    runOrderedFlow()
  }

  private fun runOrderedFlow() {
    if (isStepRunning) return
    val root = rootInActiveWindow ?: return
    if (root.packageName?.toString() != minecraftPackage) return

    val nodes = collectNodes(root)
    val screenSummary = collectSummary(nodes)

    // المرحلة 3: إذا ظهرت نافذة Set email، توقف عن الأوامر واملأ الخانة الأولى ثم الثانية فقط
    if (isSetEmailScreen(screenSummary)) {
      if (!emailFilledOnce) {
        fillFirstAndSecondEmailBoxes(root, nodes)
      }
      return
    } else {
      emailFilledOnce = false
    }

    // تجنب التدخل في القوائم الرئيسية أو الإعدادات
    if (isMenuScreen(screenSummary)) {
      return
    }

    // المرحلة 2: إذا كان المستطيل الرمادي للشات مفتوحاً، اكتب /changemail واضغط الإرسال
    val editableNodes = nodes.filter { it.isEditable }
    if (editableNodes.isNotEmpty()) {
      val now = System.currentTimeMillis()
      if (now - lastSendCommandMs >= 3200L) {
        lastSendCommandMs = now
        typeCommandAndTapSend(root, nodes, editableNodes.first())
      }
      return
    }

    // المرحلة 1: ابحث عن أيقونة الدردشة واضغطها لفتح الشات
    val now = System.currentTimeMillis()
    if (now - lastOpenChatMs >= 4500L) {
      lastOpenChatMs = now
      clickChatIcon(nodes)
    }
  }

  private fun isSetEmailScreen(summary: String): Boolean {
    return summary.contains("set email") ||
      summary.contains("enter your new email") ||
      summary.contains("repeat your new email")
  }

  private fun isMenuScreen(summary: String): Boolean {
    val menus = listOf(
      "play", "settings", "marketplace", "dressing room", "profile",
      "achievements", "resume game", "save & quit", "options",
      "اللعب", "الإعدادات", "السوق", "استئناف اللعبة", "حفظ وخروج"
    )
    return menus.any { summary.contains(it) }
  }

  private fun clickChatIcon(nodes: List<AccessibilityNodeInfo>) {
    isStepRunning = true

    val chatNode = findChatNode(nodes)
    if (chatNode != null) {
      val clicked = chatNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
      if (!clicked) {
        val rect = Rect()
        chatNode.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
          tap(rect.exactCenterX(), rect.exactCenterY())
        }
      }
    } else {
      val w = resources.displayMetrics.widthPixels.toFloat()
      val h = resources.displayMetrics.heightPixels.toFloat()
      tap(w * 0.50f, h * 0.065f)
    }

    handler.postDelayed({
      val afterRoot = rootInActiveWindow
      if (afterRoot != null) {
        val afterNodes = collectNodes(afterRoot)
        val edits = afterNodes.filter { it.isEditable }
        if (edits.isNotEmpty() && (System.currentTimeMillis() - lastSendCommandMs >= 3200L)) {
          lastSendCommandMs = System.currentTimeMillis()
          typeCommandAndTapSend(afterRoot, afterNodes, edits.first())
          return@postDelayed
        }
      }
      isStepRunning = false
    }, 650L)
  }

  private fun findChatNode(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
    for (node in nodes) {
      val t = node.text?.toString()?.trim()?.lowercase() ?: ""
      val d = node.contentDescription?.toString()?.trim()?.lowercase() ?: ""
      val id = node.viewIdResourceName?.lowercase() ?: ""
      val matched = t == "chat" || t == "شات" || d.contains("chat") || id.contains("chat")
      if (matched) {
        if (node.isClickable) return node
        val parent = node.parent
        if (parent != null && parent.isClickable) return parent
      }
    }
    return null
  }

  private fun typeCommandAndTapSend(
    root: AccessibilityNodeInfo,
    nodes: List<AccessibilityNodeInfo>,
    chatBox: AccessibilityNodeInfo
  ) {
    isStepRunning = true
    writeIntoNode(chatBox, emailCommand)

    handler.postDelayed({
      val currentRoot = rootInActiveWindow ?: root
      val currentNodes = collectNodes(currentRoot)
      val sendNode = findSendNode(currentNodes)

      if (sendNode != null) {
        val clicked = sendNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (!clicked) {
          val rect = Rect()
          sendNode.getBoundsInScreen(rect)
          if (!rect.isEmpty) {
            tap(rect.exactCenterX(), rect.exactCenterY())
          }
        }
      } else {
        // زر الإرسال في أقصى يمين شريط الدردشة السفلي
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        tap(w * 0.94f, h * 0.90f)
      }

      handler.postDelayed({
        isStepRunning = false
      }, 800L)
    }, 450L)
  }

  private fun findSendNode(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
    for (node in nodes) {
      val t = node.text?.toString()?.trim()?.lowercase() ?: ""
      val d = node.contentDescription?.toString()?.trim()?.lowercase() ?: ""
      val id = node.viewIdResourceName?.lowercase() ?: ""
      val matched = t == "send" || t == "إرسال" || d.contains("send") || id.contains("send")
      if (matched && node.isClickable) {
        return node
      }
    }
    return null
  }

  private fun fillFirstAndSecondEmailBoxes(
    root: AccessibilityNodeInfo,
    nodes: List<AccessibilityNodeInfo>
  ) {
    isStepRunning = true
    val editableBoxes = nodes.filter { it.isEditable }

    if (editableBoxes.size >= 2) {
      writeIntoNode(editableBoxes[0], emailText)
      handler.postDelayed({
        val updatedRoot = rootInActiveWindow ?: root
        val updatedEdits = collectNodes(updatedRoot).filter { it.isEditable }
        val secondBox = updatedEdits.getOrNull(1) ?: editableBoxes[1]
        writeIntoNode(secondBox, emailText)
        emailFilledOnce = true
        isStepRunning = false
      }, 450L)
      return
    }

    // احتياطي: الضغط على الخانة الأولى ثم الثانية في نافذة Set email
    val w = resources.displayMetrics.widthPixels.toFloat()
    val h = resources.displayMetrics.heightPixels.toFloat()
    val centerX = w * 0.50f
    val firstBoxY = h * 0.34f
    val secondBoxY = h * 0.56f

    tap(centerX, firstBoxY)
    handler.postDelayed({
      val r1 = rootInActiveWindow
      val e1 = r1?.let { collectNodes(it).filter { n -> n.isEditable } }.orEmpty()
      if (e1.isNotEmpty()) {
        writeIntoNode(e1.first(), emailText)
      } else {
        saveToClipboard(emailText)
      }

      handler.postDelayed({
        tap(centerX, secondBoxY)
        handler.postDelayed({
          val r2 = rootInActiveWindow
          val e2 = r2?.let { collectNodes(it).filter { n -> n.isEditable } }.orEmpty()
          if (e2.isNotEmpty()) {
            writeIntoNode(e2.last(), emailText)
          } else {
            saveToClipboard(emailText)
          }
          emailFilledOnce = true
          isStepRunning = false
        }, 450L)
      }, 450L)
    }, 450L)
  }

  private fun writeIntoNode(node: AccessibilityNodeInfo, text: String) {
    try {
      node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
      val args = Bundle().apply {
        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
      }
      val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
      if (!ok) {
        saveToClipboard(text)
        node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
      }
    } catch (_: Exception) {
      saveToClipboard(text)
    }
  }

  private fun saveToClipboard(text: String) {
    try {
      val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      cm?.setPrimaryClip(ClipData.newPlainText("mc_email_auto", text))
    } catch (_: Exception) {
    }
  }

  private fun tap(x: Float, y: Float) {
    try {
      val path = Path().apply { moveTo(x, y) }
      val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
      val gesture = GestureDescription.Builder().addStroke(stroke).build()
      dispatchGesture(gesture, null, null)
    } catch (_: Exception) {
    }
  }

  private fun collectNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
    val result = mutableListOf<AccessibilityNodeInfo>()
    fun walk(node: AccessibilityNodeInfo?) {
      if (node == null) return
      result.add(node)
      for (i in 0 until node.childCount) {
        walk(node.getChild(i))
      }
    }
    walk(root)
    return result
  }

  private fun collectSummary(nodes: List<AccessibilityNodeInfo>): String {
    val sb = StringBuilder()
    for (n in nodes) {
      n.text?.toString()?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
      n.contentDescription?.toString()?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
    }
    return sb.toString().lowercase()
  }

  override fun onInterrupt() {}

  override fun onDestroy() {
    handler.removeCallbacksAndMessages(null)
    if (instance === this) instance = null
    super.onDestroy()
  }

  companion object {
    @Volatile
    var instance: MinecraftAutoService? = null

    fun isServiceEnabled(context: Context): Boolean {
      return instance != null
    }
  }
}
