package com.rangi.servers

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

  private lateinit var rootContainer: FrameLayout
  private lateinit var btnStorage: Button
  private lateinit var btnUsage: Button
  private lateinit var btnOverlay: Button
  private lateinit var btnAccessibility: Button

  private var showPermissionsScreen = false
  private var hasLaunchedMinecraft = false
  private val handler = Handler(Looper.getMainLooper())

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    rootContainer = FrameLayout(this)
    setContentView(rootContainer)

    val savedName = getSavedPlayerName()
    if (savedName.isNotEmpty()) {
      showPermissionsScreen = true
      renderCurrentScreen()
      checkAllFourStepsAndLaunch()
    } else {
      showPermissionsScreen = false
      renderCurrentScreen()
    }
  }

  override fun onResume() {
    super.onResume()
    if (showPermissionsScreen) {
      refreshPermissionsButtons()
      handler.postDelayed({ checkAllFourStepsAndLaunch() }, 250L)
    }
  }

  override fun onDestroy() {
    handler.removeCallbacksAndMessages(null)
    super.onDestroy()
  }

  private fun renderCurrentScreen() {
    rootContainer.removeAllViews()
    if (!showPermissionsScreen) {
      buildFirstWelcomeScreen()
    } else {
      buildPermissionsScreen()
    }
  }

  private fun buildFirstWelcomeScreen() {
    val bgDrawable = GradientDrawable(
      GradientDrawable.Orientation.TOP_BOTTOM,
      intArrayOf(
        Color.parseColor("#0A0712"),
        Color.parseColor("#1A0B2E"),
        Color.parseColor("#09070F")
      )
    )
    val bgView = View(this).apply {
      background = bgDrawable
      layoutParams = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
      )
    }
    rootContainer.addView(bgView)

    val snowView = SnowfallOverlayView(this).apply {
      layoutParams = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
      )
    }
    rootContainer.addView(snowView)

    val dp = resources.displayMetrics.density
    val centerCard = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      gravity = Gravity.CENTER
      val lp = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.WRAP_CONTENT
      ).apply {
        gravity = Gravity.CENTER
        leftMargin = (28 * dp).toInt()
        rightMargin = (28 * dp).toInt()
      }
      layoutParams = lp
      setPadding(
        (20 * dp).toInt(),
        (24 * dp).toInt(),
        (20 * dp).toInt(),
        (24 * dp).toInt()
      )
      background = GradientDrawable().apply {
        setColor(Color.parseColor("#CC140C24"))
        cornerRadius = 18f * dp
        setStroke((1.5f * dp).toInt(), Color.parseColor("#9D4EDD"))
      }
    }

    val titleTv = TextView(this).apply {
      text = "サーバー"
      textSize = 24f
      setTextColor(Color.parseColor("#E0AAFF"))
      gravity = Gravity.CENTER
      setPadding(0, 0, 0, (16 * dp).toInt())
    }
    centerCard.addView(titleTv)

    val inputName = EditText(this).apply {
      hint = "name player"
      setHintTextColor(Color.parseColor("#9A82B8"))
      setTextColor(Color.WHITE)
      textSize = 15f
      gravity = Gravity.CENTER
      isSingleLine = true
      maxLines = 1
      inputType = InputType.TYPE_CLASS_TEXT
      setText(getSavedPlayerName())
      val lp = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
      ).apply {
        bottomMargin = (18 * dp).toInt()
      }
      layoutParams = lp
      setPadding(
        (14 * dp).toInt(),
        (14 * dp).toInt(),
        (14 * dp).toInt(),
        (14 * dp).toInt()
      )
      background = GradientDrawable().apply {
        setColor(Color.parseColor("#24143D"))
        cornerRadius = 12f * dp
        setStroke((1.5f * dp).toInt(), Color.parseColor("#7B2CBF"))
      }
    }
    centerCard.addView(inputName)

    // Small label above the rank dropdown
    val rankLabel = TextView(this).apply {
      text = "Выберите ранг ▼"
      textSize = 13f
      setTextColor(Color.parseColor("#9A82B8"))
      gravity = Gravity.CENTER
      setPadding(0, 0, 0, (6 * dp).toInt())
    }
    centerCard.addView(rankLabel)

    // Rank dropdown: each rank is shown in its own color (see Ranks.kt)
    val rankSpinner = Spinner(this).apply {
      adapter = RankAdapter(this@MainActivity)
      setSelection(getSavedRankIndex())
      val lp = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
      ).apply {
        bottomMargin = (18 * dp).toInt()
      }
      layoutParams = lp
      setPadding(
        (14 * dp).toInt(),
        (6 * dp).toInt(),
        (14 * dp).toInt(),
        (6 * dp).toInt()
      )
      background = GradientDrawable().apply {
        setColor(Color.parseColor("#24143D"))
        cornerRadius = 12f * dp
        setStroke((1.5f * dp).toInt(), Color.parseColor("#7B2CBF"))
      }
    }
    centerCard.addView(rankSpinner)

    val startBtn = Button(this).apply {
      text = "НАЧАТЬ ПРОЦЕСС"
      textSize = 14f
      setTextColor(Color.WHITE)
      val lp = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
      )
      layoutParams = lp
      setPadding(0, (14 * dp).toInt(), 0, (14 * dp).toInt())
      background = GradientDrawable().apply {
        setColor(Color.parseColor("#5A189A"))
        cornerRadius = 12f * dp
        setStroke((1.5f * dp).toInt(), Color.parseColor("#C77DFF"))
      }
      setOnClickListener {
        val entered = inputName.text.toString().trim()
        if (entered.isEmpty()) {
          Toast.makeText(this@MainActivity, "Введите имя игрока / Enter name player", Toast.LENGTH_SHORT).show()
          return@setOnClickListener
        }
        savePlayerName(entered)
        saveRankIndex(rankSpinner.selectedItemPosition)
        showPermissionsScreen = true
        renderCurrentScreen()
        checkAllFourStepsAndLaunch()
      }
    }
    centerCard.addView(startBtn)

    rootContainer.addView(centerCard)
  }

  private fun buildPermissionsScreen() {
    val dp = resources.displayMetrics.density
    val layout = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(Color.parseColor("#0B0B0E"))
      setPadding(
        (20 * dp).toInt(),
        (36 * dp).toInt(),
        (20 * dp).toInt(),
        (24 * dp).toInt()
      )
      layoutParams = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
      )
    }

    val title = TextView(this).apply {
      text = "Minecraft Overlay Setup"
      textSize = 22f
      setTextColor(Color.WHITE)
      setPadding(0, 0, 0, (24 * dp).toInt())
    }
    layout.addView(title)

    btnStorage = createStyledButton().apply {
      setOnClickListener { openStoragePermissionScreen() }
    }
    layout.addView(btnStorage)

    btnUsage = createStyledButton().apply {
      setOnClickListener { openUsagePermissionScreen() }
    }
    layout.addView(btnUsage)

    btnOverlay = createStyledButton().apply {
      setOnClickListener { openOverlayPermissionScreen() }
    }
    layout.addView(btnOverlay)

    btnAccessibility = createStyledButton().apply {
      setOnClickListener { openAccessibilityPermissionScreen() }
    }
    layout.addView(btnAccessibility)

    rootContainer.addView(layout)
    refreshPermissionsButtons()
  }

  private fun savePlayerName(name: String) {
    getSharedPreferences("mc_prefs", MODE_PRIVATE)
      .edit()
      .putString("manual_player_name", name)
      .apply()
  }

  private fun getSavedPlayerName(): String {
    return getSharedPreferences("mc_prefs", MODE_PRIVATE)
      .getString("manual_player_name", "")
      ?.trim()
      ?: ""
  }

  // Saves the position of the chosen rank in the Ranks.list
  private fun saveRankIndex(index: Int) {
    getSharedPreferences("mc_prefs", MODE_PRIVATE)
      .edit()
      .putInt("manual_player_rank", index)
      .apply()
  }

  private fun getSavedRankIndex(): Int {
    val index = getSharedPreferences("mc_prefs", MODE_PRIVATE)
      .getInt("manual_player_rank", 0)
    return if (index in Ranks.list.indices) index else 0
  }

  private fun hasAccessibilityEnabled(): Boolean {
    return MinecraftAutoService.isServiceEnabled(this)
  }

  private fun checkAllFourStepsAndLaunch() {
    val allFourDone = hasStorageAccess() &&
      hasUsageStatsPermission() &&
      Settings.canDrawOverlays(this) &&
      hasAccessibilityEnabled()

    if (allFourDone) {
      startService(Intent(this, OverlayService::class.java))
      if (!hasLaunchedMinecraft) {
        hasLaunchedMinecraft = true
        launchMinecraftNow()
      }
    }
  }

  private fun launchMinecraftNow() {
    val minecraftPackage = "com.mojang.minecraftpe"
    val intent = packageManager.getLaunchIntentForPackage(minecraftPackage)
    if (intent != null) {
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      startActivity(intent)
    } else {
      Toast.makeText(this, "Minecraft not installed", Toast.LENGTH_SHORT).show()
    }
  }

  private fun createStyledButton(): Button {
    val dp = resources.displayMetrics.density
    return Button(this).apply {
      textSize = 14f
      setTextColor(Color.WHITE)
      val lp = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
      ).apply {
        bottomMargin = (14 * dp).toInt()
      }
      layoutParams = lp
      setPadding(0, (14 * dp).toInt(), 0, (14 * dp).toInt())
    }
  }

  private fun styleButtonState(button: Button, done: Boolean) {
    val dp = resources.displayMetrics.density
    button.background = GradientDrawable().apply {
      setColor(if (done) Color.parseColor("#1E4620") else Color.parseColor("#23252B"))
      cornerRadius = 10f * dp
      setStroke(
        (1.5f * dp).toInt(),
        if (done) Color.parseColor("#4CAF50") else Color.parseColor("#3E424B")
      )
    }
  }

  private fun refreshPermissionsButtons() {
    val storageDone = hasStorageAccess()
    btnStorage.text = if (storageDone) {
      "✓ 1. FILE ACCESS GRANTED"
    } else {
      "1. ALLOW FILE ACCESS"
    }
    styleButtonState(btnStorage, storageDone)

    val usageDone = hasUsageStatsPermission()
    btnUsage.text = if (usageDone) {
      "✓ 2. USAGE ACCESS GRANTED"
    } else {
      "2. ALLOW USAGE ACCESS"
    }
    styleButtonState(btnUsage, usageDone)

    val overlayDone = Settings.canDrawOverlays(this)
    btnOverlay.text = if (overlayDone) {
      "✓ 3. OVERLAY READY"
    } else {
      "3. ALLOW OVERLAY"
    }
    styleButtonState(btnOverlay, overlayDone)

    val a11yDone = hasAccessibilityEnabled()
    btnAccessibility.text = if (a11yDone) {
      "✓ 4. [FINAL STEP] ACCESSIBILITY READY"
    } else {
      "4. [FINAL STEP] ALLOW ACCESSIBILITY"
    }
    styleButtonState(btnAccessibility, a11yDone)
  }

  private fun hasStorageAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      Environment.isExternalStorageManager()
    } else {
      true
    }
  }

  private fun openStoragePermissionScreen() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val intents = listOf(
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
          data = Uri.parse("package:$packageName")
        },
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
          data = Uri.parse("package:$packageName")
        }
      )
      for (intent in intents) {
        try {
          startActivity(intent)
          return
        } catch (_: Exception) {
        }
      }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      requestPermissions(
        arrayOf(
          android.Manifest.permission.READ_EXTERNAL_STORAGE,
          android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        ),
        101
      )
    }
  }

  private fun hasUsageStatsPermission(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return true
    val appOps = getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      appOps.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        packageName
      )
    } else {
      @Suppress("DEPRECATION")
      appOps.checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        packageName
      )
    }
    return mode == AppOpsManager.MODE_ALLOWED
  }

  private fun openUsagePermissionScreen() {
    val intents = listOf(
      Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
        data = Uri.parse("package:$packageName")
      },
      Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
      Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:$packageName")
      }
    )
    for (intent in intents) {
      try {
        startActivity(intent)
        return
      } catch (_: Exception) {
      }
    }
  }

  private fun openOverlayPermissionScreen() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      try {
        val intent = Intent(
          Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
          Uri.parse("package:$packageName")
        )
        startActivity(intent)
      } catch (_: Exception) {
      }
    }
  }

  private fun openAccessibilityPermissionScreen() {
    try {
      startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    } catch (_: Exception) {
      Toast.makeText(this, "Cannot open Accessibility settings", Toast.LENGTH_SHORT).show()
    }
  }
}

private class SnowfallOverlayView(context: Context) : View(context) {
  private data class Flake(
    var x: Float,
    var y: Float,
    var radius: Float,
    var speedY: Float,
    var driftX: Float,
    var alpha: Int
  )

  private val flakes = mutableListOf<Flake>()
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = Color.WHITE
    style = Paint.Style.FILL
  }
  private val snowHandler = Handler(Looper.getMainLooper())
  private val tickRunnable = object : Runnable {
    override fun run() {
      if (width > 0 && height > 0) {
        if (flakes.isEmpty()) {
          initFlakes(width, height)
        }
        for (f in flakes) {
          f.y += f.speedY
          f.x += f.driftX
          if (f.y > height + 10f) {
            f.y = -10f
            f.x = Random.nextFloat() * width
          }
          if (f.x < -10f) f.x = width + 10f
          if (f.x > width + 10f) f.x = -10f
        }
        invalidate()
      }
      snowHandler.postDelayed(this, 30L)
    }
  }

  init {
    snowHandler.post(tickRunnable)
  }

  private fun initFlakes(w: Int, h: Int) {
    flakes.clear()
    for (i in 0 until 55) {
      flakes.add(
        Flake(
          x = Random.nextFloat() * w,
          y = Random.nextFloat() * h,
          radius = 2f + Random.nextFloat() * 4.5f,
          speedY = 1.8f + Random.nextFloat() * 3.2f,
          driftX = -0.8f + Random.nextFloat() * 1.6f,
          alpha = 110 + Random.nextInt(135)
        )
      )
    }
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    for (f in flakes) {
      paint.alpha = f.alpha
      canvas.drawCircle(f.x, f.y, f.radius, paint)
    }
  }

  override fun onDetachedFromWindow() {
    snowHandler.removeCallbacks(tickRunnable)
    super.onDetachedFromWindow()
  }
}
