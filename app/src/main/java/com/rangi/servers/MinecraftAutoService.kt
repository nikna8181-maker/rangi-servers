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

  // غيّري هذه القيمة إلى الكلمة أو النص الذي تريدين وضعه في الخانتين
  private var targetInputText: String = "YOUR_TEXT_HERE"

  private var hasSentChangeMail = false
  private var hasFilledEmailFields = false

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    handler.postDelayed({ runInitialChatStep() }, 1200L)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return
    val pkg = event.packageName?.toString() ?: return
    if (pkg != targetMinecraftPackage) return

    val root = rootInActiveWindow ?: return
    val texts = collectAllTexts(root)
    val screenJoined = texts.joinToString(" ").lowercase()

    if (!hasSentChangeMail && !screenJoined.contains("set email")) {
      runInitialChatStep()
    }

    if (screenJoined.contains("set email") && !hasFilledEmailFields) {
      fillSetEmailFields(root)
    }
  }

  private fun runInitialChatStep() {
    if (hasSentChangeMail) return
    val root = rootInActiveWindow ?: return
    val editNodes = findEditableNodes(root)
    if (editNodes.isNotEmpty()) {
      val chatField = editNodes.first()
      writeOrPasteIntoNode(chatField, "/changemail")
      hasSentChangeMail = true
    } else {
      copyToClipboard("/changemail")
      val w = resources.displayMetrics.widthPixels
      val h = resources.displayMetrics.heightPixels
      tapAt((w * 0.12f), (h * 0.12f))
      hasSentChangeMail = true
    }
  }

  private fun fillSetEmailFields(root: AccessibilityNodeInfo) {
    val value = targetInputText.trim()
    if (value.isEmpty() || value == "YOUR_TEXT_HERE") return

    val editNodes = findEditableNodes(root)
    if (editNodes.size >= 2) {
      writeOrPasteIntoNode(editNodes[0], value)
      handler.postDelayed({
        writeOrPasteIntoNode(editNodes[1], value)
        hasFilledEmailFields = true
      }, 350L)
      return
    }

    val bounds = Rect()
    root.getBoundsInScreen(bounds)
    if (bounds.width() > 0 && bounds.height() > 0) {
      copyToClipboard(value)
      val firstFieldX = bounds.left + bounds.width() * 0.5f
      val firstFieldY = bounds.top + bounds.height() * 0.36f
      val secondFieldY = bounds.top + bounds.height() * 0.56f

      tapAt(firstFieldX, firstFieldY)
      handler.postDelayed({
        tapAt(firstFieldX, secondFieldY)
        hasFilledEmailFields = true
      }, 450L)
    }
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
      val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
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
