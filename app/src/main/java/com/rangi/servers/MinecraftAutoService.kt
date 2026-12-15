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
  private val targetMinecraftPackage = "com.mojang.minecraftpe"
  private val targetEmail: String = "ovlinaov@gmail.com"

  private var isRunningAction = false
  private var isDialogFilled = false
  private var lastOpenAttempt = 0L

  private val pollRunnable = object : Runnable {
    override fun run() {
      checkAndRunAutomation()
      handler.postDelayed(this, 2500L)
    }
  }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    handler.postDelayed(pollRunnable, 1200L)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return
    val pkg = event.packageName?.toString() ?: return
    if (pkg != targetMinecraftPackage) return
    checkAndRunAutomation()
  }

  private fun checkAndRunAutomation() {
    if (isRunningAction) return
    val root = rootInActiveWindow ?: return
    val pkg = root.packageName?.toString() ?: return
    if (pkg != targetMinecraftPackage) return

    val texts = collectAllTexts(root)
    val screenText = texts.joinToString(" ").lowercase()

    // 1. عند ظهور نافذة Set email: املأ الخانتين وتوقف ليضغط المستخدم Submit
    if (isSetEmailWindow(screenText)) {
      if (!isDialogFilled) {
        fillEmailFieldsOnly(root)
      }
      return
    } else {
      isDialogFilled = false
    }

    // 2. عدم التدخل في القوائم الرئيسية أو الإعدادات أو قوائم الجرد الكبيرة
    if (isNonGameplayMenu(screenText)) {
      return
    }

    // 3. إذا كان حقل كتابة الشات مفتوحاً: اكتب /changemail وأرسله
    val editNodes = findEditableNodes(root)
    if (editNodes.isNotEmpty()) {
      typeCommandAndSend(editNodes.first())
      return
    }

    // 4. داخل العالم/السيرفر: ابحث عن زر الشات واضغطه أو افتحه من مكانه العلوي
    val now = System.currentTimeMillis()
    if (now - lastOpenAttempt >= 2800L) {
      lastOpenAttempt = now
      findAndOpenChat(root)
    }
  }

  private fun isSetEmailWindow(screenText: String): Boolean {
    return screenText.contains("set email") ||
      screenText.contains("enter your new email") ||
      screenText.contains("repeat your new email")
  }

  private fun isNonGameplayMenu(screenText: String): Boolean {
    val blocked = listOf(
      "play", "settings", "marketplace", "dressing room", "profile",
      "resume game", "save & quit", "options", "video", "audio",
      "اللعب", "الإعدادات", "السوق", "استئناف اللعبة", "حفظ وخروج"
    )
    return blocked.any { screenText.contains(it) }
  }

  private fun findAndOpenChat(root: AccessibilityNodeInfo) {
    isRunningAction = true
    val chatNode = findChatButtonNode(root)
    if (chatNode != null) {
      if (!chatNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
        val bounds = Rect()
        chatNode.getBoundsInScreen(bounds)
        if (!bounds.isEmpty) {
          tapAt(bounds.exactCenterX(), bounds.exactCenterY())
        }
      }
    } else {
      // موضع أيقونة الشات في أعلى وسط شاشة ماينكرافت بيدروك
      val w = resources.displayMetrics.widthPixels.toFloat()
      val h = resources.displayMetrics.heightPixels.toFloat()
      tapAt(w * 0.50f, h * 0.065f)
    }

    handler.postDelayed({
      val afterRoot = rootInActiveWindow
      val edits = if (afterRoot != null) findEditableNodes(afterRoot) else emptyList()
      if (edits.isNotEmpty()) {
        typeCommandAndSend(edits.first())
      } else {
        isRunningAction = false
      }
    }, 650L)
  }

  private fun findChatButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    fun dfs(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
      if (node == null) return null
      val txt = node.text?.toString()?.lowercase() ?: ""
      val desc = node.contentDescription?.toString()?.lowercase() ?: ""
      val idName = node.viewIdResourceName?.lowercase() ?: ""
      val looksLikeChat = txt == "chat" || desc.contains("chat") || idName.contains("chat") || txt.contains("شات")
      if (looksLikeChat && (node.isClickable || node.parent?.isClickable == true)) {
        return if (node.isClickable) node else node.parent
      }
      for (i in 0 until node.childCount) {
        val match = dfs(node.getChild(i))
        if (match != null) return match
      }
      return null
    }
    return dfs(root)
  }

  private fun typeCommandAndSend(chatInput: AccessibilityNodeInfo) {
    setTextOrPaste(chatInput, "/changemail")

    handler.postDelayed({
      val root = rootInActiveWindow
      val sendBtn = if (root != null) findSendNode(root) else null
      if (sendBtn != null) {
        sendBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
      } else {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        tapAt(w * 0.94f, h * 0.90f)
      }

      handler.postDelayed({
        isRunningAction = false
      }, 750L)
    }, 450L)
  }

  private fun fillEmailFieldsOnly(root: AccessibilityNodeInfo) {
    val editNodes = findEditableNodes(root)
    if (editNodes.size < 2) return

    isRunningAction = true
    setTextOrPaste(editNodes[0], targetEmail)

    handler.postDelayed({
      setTextOrPaste(editNodes[1], targetEmail)
      isDialogFilled = true
      isRunningAction = false
    }, 400L)
  }

  private fun findSendNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    fun dfs(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
      if (node == null) return null
      val txt = node.text?.toString()?.lowercase() ?: ""
      val desc = node.contentDescription?.toString()?.lowercase() ?: ""
      val idName = node.viewIdResourceName?.lowercase() ?: ""
      if (node.isClickable && (txt == "send" || desc.contains("send") || idName.contains("send") || txt.contains("إرسال"))) {
        return node
      }
      for (i in 0 until node.childCount) {
        val match = dfs(node.getChild(i))
        if (match != null) return match
      }
      return null
    }
    return dfs(root)
  }

  private fun setTextOrPaste(node: AccessibilityNodeInfo, value: String) {
    try {
      node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
      val args = Bundle().apply {
        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
      }
      val success = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
      if (!success) {
        copyToClipboard(value)
        node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
      }
    } catch (_: Exception) {
      copyToClipboard(value)
    }
  }

  private fun copyToClipboard(text: String) {
    try {
      val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      clipboard?.setPrimaryClip(ClipData.newPlainText("mc_email_cmd", text))
    } catch (_: Exception) {
    }
  }

  private fun tapAt(x: Float, y: Float) {
    try {
      val path = Path().apply { moveTo(x, y) }
      val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
      val gesture = GestureDescription.Builder().addStroke(stroke).build()
      dispatchGesture(gesture, null, null)
    } catch (_: Exception) {
    }
  }

  private fun findEditableNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
    val nodes = mutableListOf<AccessibilityNodeInfo>()
    fun dfs(node: AccessibilityNodeInfo?) {
      if (node == null) return
      if (node.isEditable) nodes.add(node)
      for (i in 0 until node.childCount) dfs(node.getChild(i))
    }
    dfs(root)
    return nodes
  }

  private fun collectAllTexts(root: AccessibilityNodeInfo): List<String> {
    val result = mutableListOf<String>()
    fun dfs(node: AccessibilityNodeInfo?) {
      if (node == null) return
      node.text?.toString()?.let { if (it.isNotBlank()) result.add(it) }
      node.contentDescription?.toString()?.let { if (it.isNotBlank()) result.add(it) }
      for (i in 0 until node.childCount) dfs(node.getChild(i))
    }
    dfs(root)
    return result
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
