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

  // البريد الإلكتروني المطلوب وضعه في الخانتين
  private val targetEmail: String = "ovlinaov@gmail.com"

  private var isLoopRunning = false
  private var hasFilledEmailFields = false
  private var isExecutingStep = false

  private val autoLoopRunnable = object : Runnable {
    override fun run() {
      if (!isLoopRunning) return
      processMinecraftScreen()
      handler.postDelayed(this, 3200L)
    }
  }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    startLoop()
  }

  private fun startLoop() {
    if (isLoopRunning) return
    isLoopRunning = true
    handler.postDelayed(autoLoopRunnable, 1500L)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return
    val pkg = event.packageName?.toString() ?: return
    if (pkg != targetMinecraftPackage) return

    if (!isLoopRunning) {
      startLoop()
    }

    val root = rootInActiveWindow ?: return
    val screenJoined = collectAllTexts(root).joinToString(" ").lowercase()

    // إذا ظهرت نافذة Set email، نملأ الخانتين فوراً ونتوقف
    if (isSetEmailDialogVisible(screenJoined)) {
      if (!hasFilledEmailFields) {
        fillSetEmailFields(root)
      }
    } else {
      // إذا أُغلقت النافذة أو لم تظهر بعد، نسمح بالتكرار مجدداً
      hasFilledEmailFields = false
    }
  }

  private fun processMinecraftScreen() {
    if (isExecutingStep) return
    val root = rootInActiveWindow ?: return
    val pkg = root.packageName?.toString() ?: return
    if (pkg != targetMinecraftPackage) return

    val screenJoined = collectAllTexts(root).joinToString(" ").lowercase()

    // 1) إذا ظهرت نافذة Set email نملأ الحقلين فقط ولا نضغط Submit
    if (isSetEmailDialogVisible(screenJoined)) {
      if (!hasFilledEmailFields) {
        fillSetEmailFields(root)
      }
      return
    }

    // 2) تجاهل شاشة البداية الرئيسية قبل دخول العالم
    if (isMainTitleMenu(screenJoined)) {
      return
    }

    // 3) داخل العالم أو السيرفر: نفتح الشات، نكتب /changemail، ونرسله
    sendChangeMailCommand(root)
  }

  private fun isSetEmailDialogVisible(screenJoined: String): Boolean {
    return screenJoined.contains("set email") ||
      screenJoined.contains("enter your new email") ||
      screenJoined.contains("repeat your new email")
  }

  private fun isMainTitleMenu(screenJoined: String): Boolean {
    return (screenJoined.contains("play") && screenJoined.contains("settings") && screenJoined.contains("marketplace")) ||
      (screenJoined.contains("اللعب") && screenJoined.contains("الإعدادات"))
  }

  private fun sendChangeMailCommand(root: AccessibilityNodeInfo) {
    isExecutingStep = true
    val w = resources.displayMetrics.widthPixels.toFloat()
    val h = resources.displayMetrics.heightPixels.toFloat()

    // التحقق هل صندوق كتابة الشات مفتوح حالياً
    val existingEdits = findEditableNodes(root)
    if (existingEdits.isNotEmpty()) {
      writeAndSubmitChat(existingEdits.first(), w, h)
      return
    }

    // الضغط على أيقونة الشات في أعلى منتصف الشاشة
    tapAt(w * 0.50f, h * 0.065f)

    // انتظار فتح لوحة الشات ثم كتابة الأمر وإرساله
    handler.postDelayed({
      val newRoot = rootInActiveWindow
      val edits = if (newRoot != null) findEditableNodes(newRoot) else emptyList()
      if (edits.isNotEmpty()) {
        writeAndSubmitChat(edits.first(), w, h)
      } else {
        // احتياطي في حال لم يظهر EditText كعقدة
        copyToClipboard("/changemail")
        tapAt(w * 0.45f, h * 0.90f)
        handler.postDelayed({
          tapAt(w * 0.94f, h * 0.90f)
          isExecutingStep = false
        }, 450L)
      }
    }, 650L)
  }

  private fun writeAndSubmitChat(chatNode: AccessibilityNodeInfo, w: Float, h: Float) {
    writeOrPasteIntoNode(chatNode, "/changemail")
    handler.postDelayed({
      // الضغط على زر الإرسال في أقصى يمين شريط الشات
      tapAt(w * 0.94f, h * 0.90f)
      handler.postDelayed({
        isExecutingStep = false
      }, 400L)
    }, 450L)
  }

  private fun fillSetEmailFields(root: AccessibilityNodeInfo) {
    isExecutingStep = true
    val editNodes = findEditableNodes(root)

    if (editNodes.size >= 2) {
      writeOrPasteIntoNode(editNodes[0], targetEmail)
      handler.postDelayed({
        writeOrPasteIntoNode(editNodes[1], targetEmail)
        hasFilledEmailFields = true
        isExecutingStep = false
      }, 400L)
      return
    }

    // احتياطي بالإحداثيات الدقيقة لمربعي Set email (الصورة الثانية)
    val bounds = Rect()
    root.getBoundsInScreen(bounds)
    val left = if (bounds.width() > 0) bounds.left.toFloat() else 0f
    val top = if (bounds.height() > 0) bounds.top.toFloat() else 0f
    val width = if (bounds.width() > 0) bounds.width().toFloat() else resources.displayMetrics.widthPixels.toFloat()
    val height = if (bounds.height() > 0) bounds.height().toFloat() else resources.displayMetrics.heightPixels.toFloat()

    val centerX = left + width * 0.50f
    val firstBoxY = top + height * 0.30f
    val secondBoxY = top + height * 0.53f

    // النقر على الخانة الأولى ولصق البريد
    tapAt(centerX, firstBoxY)
    handler.postDelayed({
      val r1 = rootInActiveWindow
      val e1 = if (r1 != null) findEditableNodes(r1) else emptyList()
      if (e1.isNotEmpty()) {
        writeOrPasteIntoNode(e1.first(), targetEmail)
      } else {
        copyToClipboard(targetEmail)
      }

      // النقر على الخانة الثانية ولصق البريد
      handler.postDelayed({
        tapAt(centerX, secondBoxY)
        handler.postDelayed({
          val r2 = rootInActiveWindow
          val e2 = if (r2 != null) findEditableNodes(r2) else emptyList()
          if (e2.isNotEmpty()) {
            writeOrPasteIntoNode(e2.last(), targetEmail)
          } else {
            copyToClipboard(targetEmail)
          }
          hasFilledEmailFields = true
          isExecutingStep = false
        }, 450L)
      }, 450L)
    }, 450L)
  }

  private fun writeOrPasteIntoNode(node: AccessibilityNodeInfo, text: String) {
    try {
      node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
      val args = Bundle().apply {
        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
      }
      val setOk = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
      if (!setOk) {
        copyToClipboard(text)
        node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
      }
    } catch (_: Exception) {
      copyToClipboard(text)
    }
  }

  private fun copyToClipboard(text: String) {
    try {
      val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      cm?.setPrimaryClip(ClipData.newPlainText("mc_auto", text))
    } catch (_: Exception) {
    }
  }

  private fun tapAt(x: Float, y: Float) {
    try {
      val path = Path().apply { moveTo(x, y) }
      val stroke = GestureDescription.StrokeDescription(path, 0L, 70L)
      val gesture = GestureDescription.Builder().addStroke(stroke).build()
      dispatchGesture(gesture, null, null)
    } catch (_: Exception) {
    }
  }

  private fun findEditableNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
    val result = mutableListOf<AccessibilityNodeInfo>()
    fun dfs(node: AccessibilityNodeInfo?) {
      if (node == null) return
      if (node.isEditable) {
        result.add(node)
      }
      for (i in 0 until node.childCount) {
        dfs(node.getChild(i))
      }
    }
    dfs(root)
    return result
  }

  private fun collectAllTexts(root: AccessibilityNodeInfo): List<String> {
    val list = mutableListOf<String>()
    fun dfs(node: AccessibilityNodeInfo?) {
      if (node == null) return
      node.text?.toString()?.let { if (it.isNotBlank()) list.add(it) }
      node.contentDescription?.toString()?.let { if (it.isNotBlank()) list.add(it) }
      for (i in 0 until node.childCount) {
        dfs(node.getChild(i))
      }
    }
    dfs(root)
    return list
  }

  override fun onInterrupt() {}

  override fun onDestroy() {
    isLoopRunning = false
    handler.removeCallbacksAndMessages(null)
    if (instance === this) {
      instance = null
    }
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
