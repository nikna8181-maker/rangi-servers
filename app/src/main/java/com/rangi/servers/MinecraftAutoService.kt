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
  private val targetEmail = "ovlinaov@gmail.com"
  private val chatCommand = "/changemail"

  private var busy = false
  private var emailDoneForCurrentDialog = false
  private var lastChatTapTime = 0L
  private var lastCommandSendTime = 0L

  // Relative screen coordinates for gameplay and dialog steps
  private val chatIconX = 0.50f
  private val chatIconY = 0.045f

  // Bottom grey chat input box and right send arrow button
  private val greyBoxX = 0.45f
  private val greyBoxY = 0.90f
  private val sendArrowX = 0.94f
  private val sendArrowY = 0.90f

  // First and second email fields inside the Set email dialog
  private val emailFirstBoxX = 0.50f
  private val emailFirstBoxY = 0.34f
  private val emailSecondBoxX = 0.50f
  private val emailSecondBoxY = 0.56f

  private val watcherRunnable = object : Runnable {
    override fun run() {
      runPreciseSequence()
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
    if (event.packageName?.toString() != minecraftPackage) return
    runPreciseSequence()
  }

  private fun runPreciseSequence() {
    if (busy) return
    val root = rootInActiveWindow ?: return
    if (root.packageName?.toString() != minecraftPackage) return

    val nodes = flattenNodes(root)
    val screenSummary = summarizeScreenText(nodes)

    // Step 3 & 4: When Set email dialog appears, stop sending commands and fill first then second field
    if (isSetEmailDialog(screenSummary)) {
      if (!emailDoneForCurrentDialog) {
        fillFirstThenSecondEmail(root, nodes)
      }
      return
    } else {
      emailDoneForCurrentDialog = false
    }

    // Ignore main menus and settings screens
    if (isMainMenuOrSettings(screenSummary)) {
      return
    }

    // Step 2: If chat input is open, tap grey box, type command, and tap send
    val editableNodes = nodes.filter { it.isEditable }
    if (editableNodes.isNotEmpty()) {
      val now = System.currentTimeMillis()
      if (now - lastCommandSendTime >= 3200L) {
        lastCommandSendTime = now
        typeCommandAndClickSend(root, nodes, editableNodes.first())
      }
      return
    }

    // Step 1: Locate and tap the chat icon accurately in gameplay
    val now = System.currentTimeMillis()
    if (now - lastChatTapTime >= 4500L) {
      lastChatTapTime = now
      openChatIconAccurately(nodes)
    }
  }

  private fun isSetEmailDialog(summary: String): Boolean {
    return summary.contains("set email") ||
      summary.contains("enter your new email") ||
      summary.contains("repeat your new email")
  }

  private fun isMainMenuOrSettings(summary: String): Boolean {
    val menus = listOf(
      "play", "settings", "marketplace", "dressing room", "profile",
      "achievements", "resume game", "save & quit", "options"
    )
    return menus.any { summary.contains(it) }
  }

  private fun openChatIconAccurately(nodes: List<AccessibilityNodeInfo>) {
    busy = true
    val w = resources.displayMetrics.widthPixels.toFloat()
    val h = resources.displayMetrics.heightPixels.toFloat()

    val chatNode = findChatNode(nodes)
    if (chatNode != null) {
      val clicked = chatNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
      if (!clicked) {
        val rect = Rect()
        chatNode.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
          tapScreen(rect.exactCenterX(), rect.exactCenterY())
        } else {
          tapScreen(w * chatIconX, h * chatIconY)
        }
      }
    } else {
      tapScreen(w * chatIconX, h * chatIconY)
    }

    handler.postDelayed({
      val afterRoot = rootInActiveWindow
      if (afterRoot != null) {
        val afterNodes = flattenNodes(afterRoot)
        val edits = afterNodes.filter { it.isEditable }
        if (edits.isNotEmpty() && (System.currentTimeMillis() - lastCommandSendTime >= 3200L)) {
          lastCommandSendTime = System.currentTimeMillis()
          typeCommandAndClickSend(afterRoot, afterNodes, edits.first())
          return@postDelayed
        }
      }
      busy = false
    }, 650L)
  }

  private fun findChatNode(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
    for (node in nodes) {
      val t = node.text?.toString()?.trim()?.lowercase() ?: ""
      val d = node.contentDescription?.toString()?.trim()?.lowercase() ?: ""
      val id = node.viewIdResourceName?.lowercase() ?: ""
      val matched = t == "chat" || d.contains("chat") || id.contains("chat")
      if (matched) {
        if (node.isClickable) return node
        val parent = node.parent
        if (parent != null && parent.isClickable) return parent
      }
    }
    return null
  }

  private fun typeCommandAndClickSend(
    root: AccessibilityNodeInfo,
    nodes: List<AccessibilityNodeInfo>,
    chatBox: AccessibilityNodeInfo
  ) {
    busy = true
    val w = resources.displayMetrics.widthPixels.toFloat()
    val h = resources.displayMetrics.heightPixels.toFloat()

    // 1. Tap the bottom grey chat input box
    tapScreen(w * greyBoxX, h * greyBoxY)

    handler.postDelayed({
      val refreshedRoot = rootInActiveWindow ?: root
      val refreshedEdits = flattenNodes(refreshedRoot).filter { it.isEditable }
      val targetInput = refreshedEdits.firstOrNull() ?: chatBox

      // 2. Write command inside the grey input box
      writeIntoNode(targetInput, chatCommand)

      handler.postDelayed({
        val sendRoot = rootInActiveWindow ?: refreshedRoot
        val sendNodes = flattenNodes(sendRoot)
        val sendNode = findSendNode(sendNodes)

        // 3. Tap the send arrow button on the right
        if (sendNode != null) {
          val clicked = sendNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
          if (!clicked) {
            val rect = Rect()
            sendNode.getBoundsInScreen(rect)
            if (!rect.isEmpty) {
              tapScreen(rect.exactCenterX(), rect.exactCenterY())
            } else {
              tapScreen(w * sendArrowX, h * sendArrowY)
            }
          }
        } else {
          tapScreen(w * sendArrowX, h * sendArrowY)
        }

        handler.postDelayed({
          busy = false
        }, 850L)
      }, 450L)
    }, 250L)
  }

  private fun findSendNode(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
    for (node in nodes) {
      val t = node.text?.toString()?.trim()?.lowercase() ?: ""
      val d = node.contentDescription?.toString()?.trim()?.lowercase() ?: ""
      val id = node.viewIdResourceName?.lowercase() ?: ""
      val matched = t == "send" || d.contains("send") || id.contains("send")
      if (matched && node.isClickable) {
        return node
      }
    }
    return null
  }

  private fun fillFirstThenSecondEmail(
    root: AccessibilityNodeInfo,
    nodes: List<AccessibilityNodeInfo>
  ) {
    busy = true
    val editableBoxes = nodes.filter { it.isEditable }

    if (editableBoxes.size >= 2) {
      // Fill first email input field
      writeIntoNode(editableBoxes[0], targetEmail)

      // Fill second email input field and halt so user can tap Submit
      handler.postDelayed({
        val updatedRoot = rootInActiveWindow ?: root
        val updatedEdits = flattenNodes(updatedRoot).filter { it.isEditable }
        val secondBox = updatedEdits.getOrNull(1) ?: editableBoxes[1]
        writeIntoNode(secondBox, targetEmail)
        emailDoneForCurrentDialog = true
        busy = false
      }, 450L)
      return
    }

    val w = resources.displayMetrics.widthPixels.toFloat()
    val h = resources.displayMetrics.heightPixels.toFloat()
    val cx = w * emailFirstBoxX
    val firstY = h * emailFirstBoxY
    val secondY = h * emailSecondBoxY

    // Tap first email input box and set email
    tapScreen(cx, firstY)
    handler.postDelayed({
      val r1 = rootInActiveWindow
      val e1 = r1?.let { flattenNodes(it).filter { n -> n.isEditable } }.orEmpty()
      if (e1.isNotEmpty()) {
        writeIntoNode(e1.first(), targetEmail)
      } else {
        copyToClipboard(targetEmail)
      }

      // Move down to second email input box, set email, and halt
      handler.postDelayed({
        tapScreen(cx, secondY)
        handler.postDelayed({
          val r2 = rootInActiveWindow
          val e2 = r2?.let { flattenNodes(it).filter { n -> n.isEditable } }.orEmpty()
          if (e2.isNotEmpty()) {
            writeIntoNode(e2.last(), targetEmail)
          } else {
            copyToClipboard(targetEmail)
          }
          emailDoneForCurrentDialog = true
          busy = false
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
      cm?.setPrimaryClip(ClipData.newPlainText("mc_email_fill", text))
    } catch (_: Exception) {
    }
  }

  private fun tapScreen(x: Float, y: Float) {
    try {
      val path = Path().apply { moveTo(x, y) }
      val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
      val gesture = GestureDescription.Builder().addStroke(stroke).build()
      dispatchGesture(gesture, null, null)
    } catch (_: Exception) {
    }
  }

  private fun flattenNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
    val list = mutableListOf<AccessibilityNodeInfo>()
    fun dfs(node: AccessibilityNodeInfo?) {
      if (node == null) return
      list.add(node)
      for (i in 0 until node.childCount) {
        dfs(node.getChild(i))
      }
    }
    dfs(root)
    return list
  }

  private fun summarizeScreenText(nodes: List<AccessibilityNodeInfo>): String {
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
