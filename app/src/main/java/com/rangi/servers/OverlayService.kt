package com.rangi.servers

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

class OverlayService : AccessibilityService() {

    companion object {
        // عدّل الأمر والبريد والنسق حسب السيرفر والواجهة المطلوبة
        private const val CHAT_COMMAND = "/rank"
        private const val EMAIL_TEXT = "ovlinaov@gmail.com"
    }

    private var windowManager: WindowManager? = null
    private var bannerView: View? = null
    private var bannerParams: WindowManager.LayoutParams? = null

    private var tvBannerPlayerName: TextView? = null
    private var tvBannerRank: TextView? = null
    private var btnStartProcess: Button? = null
    private var btnCompleteStep: Button? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var hasEnteredServer = false
    private var processStarted = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        createFloatingBanner()
        refreshUserData()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refreshUserData()
        if (bannerView == null && canShowOverlay()) {
            createFloatingBanner()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun canShowOverlay(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun refreshUserData() {
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val name = prefs.getString(MainActivity.KEY_PLAYER_NAME, "---") ?: "---"
        val rank = prefs.getString(MainActivity.KEY_RANK_TITLE, "---") ?: "---"
        val colorHex = prefs.getString(MainActivity.KEY_RANK_COLOR, "#FFFFFF") ?: "#FFFFFF"

        tvBannerPlayerName?.text = "الاسم: $name"
        tvBannerRank?.let { rankView ->
            rankView.text = "الرتبة: $rank"
            try {
                rankView.setTextColor(Color.parseColor(colorHex))
            } catch (_: IllegalArgumentException) {
                rankView.setTextColor(Color.WHITE)
            }
        }
    }

    private fun createFloatingBanner() {
        if (!canShowOverlay() || bannerView != null) {
            return
        }

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val inflated = LayoutInflater.from(this).inflate(R.layout.floating_banner, null)
        bannerView = inflated

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 160
        }
        bannerParams = params

        tvBannerPlayerName = inflated.findViewById(R.id.tvBannerPlayerName)
        tvBannerRank = inflated.findViewById(R.id.tvBannerRank)
        btnStartProcess = inflated.findViewById(R.id.btnStartProcess)
        btnCompleteStep = inflated.findViewById(R.id.btnCompleteStep)

        // يبقى زر "بدء العملية" مخفياً حتى رصد الدخول إلى السيرفر
        btnStartProcess?.visibility = if (hasEnteredServer && !processStarted) View.VISIBLE else View.GONE
        btnCompleteStep?.visibility = View.GONE

        enableDragOnBanner(inflated, params)

        btnStartProcess?.setOnClickListener { startFirstStage() }
        btnCompleteStep?.setOnClickListener { runSecondStageEmailFields() }

        windowManager?.addView(inflated, params)
        refreshUserData()
    }

    private fun enableDragOnBanner(targetView: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        targetView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager?.updateViewLayout(targetView, params)
                    true
                }
                else -> false
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkgName = event.packageName?.toString() ?: return
        if (pkgName != "com.mojang.minecraftpe") return

        if (bannerView == null && canShowOverlay()) {
            createFloatingBanner()
        }

        val root = rootInActiveWindow ?: return
        try {
            if (!hasEnteredServer && detectServerEntered(root)) {
                hasEnteredServer = true
                mainHandler.post {
                    if (!processStarted) {
                        btnStartProcess?.visibility = View.VISIBLE
                    }
                }
            }

            if (processStarted && detectEmailDialog(root)) {
                mainHandler.post {
                    btnCompleteStep?.visibility = View.VISIBLE
                }
            }
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    private fun detectServerEntered(root: AccessibilityNodeInfo): Boolean {
        val texts = mutableListOf<String>()
        collectTexts(root, texts)
        return texts.any { text ->
            val lower = text.lowercase()
            lower.contains("spawn") || lower.contains("lobby") || lower.contains("server") ||
                lower.contains("سيرفر") || lower.contains("اللوبي")
        }
    }

    private fun detectEmailDialog(root: AccessibilityNodeInfo): Boolean {
        val texts = mutableListOf<String>()
        collectTexts(root, texts)
        return texts.any { text ->
            val lower = text.lowercase()
            lower.contains("email") || lower.contains("e-mail") || lower.contains("بريد")
        }
    }

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null) return
        node.text?.let { out.add(it.toString()) }
        node.contentDescription?.let { out.add(it.toString()) }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            if (child != null) {
                collectTexts(child, out)
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }

    // المرحلة الأولى: فتح الشات، إرسال الأمر، ثم انتظار 1 إلى 2 ثانية
    private fun startFirstStage() {
        processStarted = true
        btnStartProcess?.visibility = View.GONE

        // نقرة لفتح الشات (عدّل الإحداثيات حسب مكان زر الشات في شاشتك)
        tapAt(120f, 120f)

        mainHandler.postDelayed({
            setTextOnFirstEditText(CHAT_COMMAND)
            mainHandler.postDelayed({
                Toast.makeText(this, "بانتظار نافذة الإيميل...", Toast.LENGTH_SHORT).show()
                btnCompleteStep?.visibility = View.VISIBLE
            }, 1500)
        }, 500)
    }

    // المرحلة الثانية عند ضغط "أكمل": الخانة الأولى ثم الثانية ثم الوقوف
    private fun runSecondStageEmailFields() {
        btnCompleteStep?.visibility = View.GONE

        val root = rootInActiveWindow
        if (root == null) {
            Toast.makeText(this, "تعذر قراءة نافذة الإيميل", Toast.LENGTH_SHORT).show()
            return
        }

        val editFields = mutableListOf<AccessibilityNodeInfo>()
        findEditableNodes(root, editFields)

        if (editFields.size >= 1) {
            val firstField = editFields[0]
            firstField.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            setNodeText(firstField, EMAIL_TEXT)
        }

        if (editFields.size >= 2) {
            mainHandler.postDelayed({
                val secondField = editFields[1]
                secondField.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                setNodeText(secondField, EMAIL_TEXT)
                recycleNodes(editFields)
                @Suppress("DEPRECATION")
                root.recycle()
                Toast.makeText(this, "تم تعبئة الخانتين وتوقف التنفيذ", Toast.LENGTH_SHORT).show()
            }, 400)
        } else {
            recycleNodes(editFields)
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    private fun setTextOnFirstEditText(text: String) {
        val root = rootInActiveWindow ?: return
        val editFields = mutableListOf<AccessibilityNodeInfo>()
        findEditableNodes(root, editFields)
        if (editFields.isNotEmpty()) {
            val target = editFields[0]
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            setNodeText(target, text)
        }
        recycleNodes(editFields)
        @Suppress("DEPRECATION")
        root.recycle()
    }

    private fun setNodeText(node: AccessibilityNodeInfo?, text: String) {
        if (node == null) return
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findEditableNodes(node: AccessibilityNodeInfo?, result: MutableList<AccessibilityNodeInfo>) {
        if (node == null) return
        if (node.isEditable) {
            @Suppress("DEPRECATION")
            result.add(AccessibilityNodeInfo.obtain(node))
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            if (child != null) {
                findEditableNodes(child, result)
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }

    private fun recycleNodes(nodes: List<AccessibilityNodeInfo>) {
        for (n in nodes) {
            @Suppress("DEPRECATION")
            n.recycle()
        }
    }

    private fun tapAt(x: Float, y: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 80)
        val builder = GestureDescription.Builder().addStroke(stroke)
        dispatchGesture(builder.build(), null, null)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        bannerView?.let { view ->
            windowManager?.removeView(view)
            bannerView = null
        }
    }
}
