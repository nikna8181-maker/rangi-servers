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
  private val chatCommand: String = "/changemail"

  private var busy = false
  private var emailAlreadyFilled = false
  private var lastChatTriggerTime = 0L
  private var lastCommandSentTime = 0L

  private val smartWatcher = object : Runnable {
    override fun run() {
      evaluateSmartState()
      handler.postDelayed(this, 2600L)
    }
  }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    handler.postDelayed(smartWatcher, 1200L)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return
    val pkg = event.packageName?.toString() ?: return
    if (pkg != targetMinecraftPackage) return
    evaluateSmartState()
  }

  private fun evaluateSmartState() {
    if (busy) return
    val root = rootInActiveWindow ?: return
    if (root.packageName?.toString() != targetMinecraftPackage) return

    val allNodes = collectAllNodes(root)
    val screenText = extractScreenSummary(allNodes)

    // 1. حالة نافذة Set email: املأ الخانتين وتوقف ليضغط المستخدم موافق
    if (isEmailDialog(screenText)) {
      if (!emailAlreadyFilled) {
        smartFillEmailDialog(root, allNodes)
      }
      return
    } else {
      emailAlreadyFilled = false
    }

    // 2. لا تتدخل في القوائم الرئيسية أو الإعدادات أو شاشات القوائم الكبيرة
    if (isMenuOrNonGameplay(screenText, allNodes)) {
      return
    }

    // 3. إذا كان حقل الدردشة مفتوحاً بالفعل: اكتب /changemail وأرسله مرة واحدة ثم انتظر
    val editableNodes = allNodes.filter { it.isEditable }
    if (editableNodes.isNotEmpty()) {
      val now = System.currentTimeMillis()
      if (now - lastCommandSentTime >= 3500L) {
        lastCommandSentTime = now
        smartSendCommand(root, allNodes, editableNodes.first())
      }
      return
    }

    // 4. داخل اللعب: ابحث بذكاء عن زر الدردشة وافتحه بهدوء كل 5 ثوانٍ بحد أقصى
    val now = System.currentTimeMillis()
    if (now - lastChatTriggerTime >= 5000L) {
      lastChatTriggerTime = now
      smartOpenChat(root, allNodes)
    }
  }

  private fun isEmailDialog(screenText: String): Boolean {
    return screenText.contains("set email") ||
      screenText.contains("enter your new email") ||
      screenText.contains("repeat your new email")
  }

  private fun isMenuOrNonGameplay(screenText: String, nodes: List<AccessibilityNodeInfo>): Boolean {
    val menuWords = listOf(
      "play", "settings", "marketplace", "dressing room", "profile",
      "achievements", "resume game", "save & quit", "options", "video",
      "audio", "controls", "keyboard & mouse", "controller",
      "اللعب", "الإعدادات", "السوق", "غرفة الملابس", "الملف الشخصي",
      "استئناف اللعبة", "حفظ وخروج"
    )
    if (menuWords.any { screenText.contains(it) }) return true

    // إذا كان هناك عدد كبير من النصوص فغالباً هي قائمة أو نافذة خيارات وليست واجهة اللعب العادية
    val meaningfulTexts = nodes.mapNotNull {
      it.text?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() }
    }
    return meaningfulTexts.size > 28
  }

  private fun smartOpenChat(root: AccessibilityNodeInfo, nodes: List<AccessibilityNodeInfo>) {
    busy = true

    val chatNode = findBestChatNode(nodes)
    if (chatNode != null) {
      val clicked = chatNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
      if (!clicked) {
        val bounds = Rect()
        chatNode.getBoundsInScreen(bounds)
        if (!bounds.isEmpty) {
          tapPoint(bounds.exactCenterX(), bounds.exactCenterY())
        }
      }
    } else {
      // موضع زر الدردشة في أعلى وسط شاشة ماينكرافت بيدروك
      val w = resources.displayMetrics.widthPixels.toFloat()
      val h = resources.displayMetrics.heightPixels.toFloat()
      tapPoint(w * 0.50f, h * 0.065f)
    }

    // بعد فتح الدردشة، إذا ظهر حقل الإدخال نكتب الأمر ونرسله فوراً
    handler.postDelayed({
      val afterRoot = rootInActiveWindow
      if (afterRoot != null) {
        val afterNodes = collectAllNodes(afterRoot)
        val edits = afterNodes.filter { it.isEditable }
        if (edits.isNotEmpty() && (System.currentTimeMillis() - lastCommandSentTime >= 3500L)) {
          lastCommandSentTime = System.currentTimeMillis()
          smartSendCommand(afterRoot, afterNodes, edits.first())
          return@postDelayed
        }
      }
      busy = false
    }, 650L)
  }

  private fun findBestChatNode(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
    for (node in nodes) {
      val txt = node.text?.toString()?.trim()?.lowercase() ?: ""
      val desc = node.contentDescription?.toString()?.trim()?.lowercase() ?: ""
      val viewId = node.viewIdResourceName?.lowercase() ?: ""

      val matchesChat = txt == "chat" ||
        txt == "شات" ||
        desc.contains("chat") ||
        desc.contains("message") ||
        viewId.contains("chat")

      if (matchesChat) {
        if (node.isClickable) return node
        val parent = node.parent
        if (parent != null && parent.isClickable) return parent
      }
    }
    return null
  }

  private fun smartSendCommand(
    root: AccessibilityNodeInfo,
    nodes: List<AccessibilityNodeInfo>,
    inputNode: AccessibilityNodeInfo
  ) {
    busy = true
    writeTextSmartly(inputNode, chatCommand)

    handler.postDelayed({
      val currentRoot = rootInActiveWindow ?: root
      val currentNodes = collectAllNodes(currentRoot)
      val sendNode = findBestSendNode(currentNodes)

      if (sendNode != null) {
        val clicked = sendNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (!clicked) {
          val bounds = Rect()
          sendNode.getBoundsInScreen(bounds)
          if (!bounds.isEmpty) {
            tapPoint(bounds.exactCenterX(), bounds.exactCenterY())
          }
        }
      } else {
        // زر الإرسال في أقصى يمين شريط الدردشة السفلي
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        tapPoint(w * 0.94f, h * 0.90f)
      }

      handler.postDelayed({
        busy = false
      }, 900L)
    }, 500L)
  }

  private fun findBestSendNode(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
    for (node in nodes) {
      val txt = node.text?.toString()?.trim()?.lowercase() ?: ""
      val desc = node.contentDescription?.toString()?.trim()?.lowercase() ?: ""
      val viewId = node.viewIdResourceName?.lowercase() ?: ""

      val matchesSend = txt == "send" ||
        txt == "إرسال" ||
        desc.contains("send") ||
        desc.contains("submit") ||
        viewId.contains("send")

      if (matchesSend && node.isClickable) {
        return node
      }
    }
    return null
  }

  private fun smartFillEmailDialog(root: AccessibilityNodeInfo, nodes: List<AccessibilityNodeInfo>) {
    val editBoxes = nodes.filter { it.isEditable }
    if (editBoxes.size < 2) return

    busy = true
    writeTextSmartly(editBoxes[0], targetEmail)

    handler.postDelayed({
      val updatedRoot = rootInActiveWindow ?: root
      val updatedEdits = collectAllNodes(updatedRoot).filter { it.isEditable }
      val secondBox = updatedEdits.getOrNull(1) ?: editBoxes[1]
      writeTextSmartly(secondBox, targetEmail)

      emailAlreadyFilled = true
      busy = false
      // يتوقف هنا تماماً لتضغطي موافق / Submit بنفسك
    }, 450L)
  }

  private fun writeTextSmartly(node: AccessibilityNodeInfo, value: String) {
    try {
      node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
      val args = Bundle().apply {
        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
      }
      val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
      if (!ok) {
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
      clipboard?.setPrimaryClip(ClipData.newPlainText("mc_smart_cmd", text))
    } catch (_: Exception) {
    }
  }

  private fun tapPoint(x: Float, y: Float) {
    try {
      val path = Path().apply { moveTo(x, y) }
      val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
      val gesture = GestureDescription.Builder().addStroke(stroke).build()
      dispatchGesture(gesture, null, null)
    } catch (_: Exception) {
    }
  }

  private fun collectAllNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
    val list = mutableListOf<AccessibilityNodeInfo>()
    fun walk(node: AccessibilityNodeInfo?) {
      if (node == null) return
      list.add(node)
      for (i in 0 until node.childCount) {
        walk(node.getChild(i))
      }
    }
    walk(root)
    return list
  }

  private fun extractScreenSummary(nodes: List<AccessibilityNodeInfo>): String {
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
