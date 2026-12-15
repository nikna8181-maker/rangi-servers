package com.rangi.servers

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

  private lateinit var btnStorage: Button
  private lateinit var btnUsage: Button
  private lateinit var btnOverlay: Button
  private lateinit var btnPickFolder: Button

  private var hasLaunchedMinecraft = false
  private val handler = Handler(Looper.getMainLooper())
  private val pickOptionsRequest = 2026

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val layout = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(Color.parseColor("#18191C"))
      setPadding(48, 80, 48, 48)
    }

    val title = TextView(this).apply {
      text = "Minecraft Overlay Setup"
      textSize = 22f
      setTextColor(Color.WHITE)
      setPadding(0, 0, 0, 36)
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
      setOnClickListener {
        if (!Settings.canDrawOverlays(this@MainActivity)) {
          openOverlayPermissionScreen()
        } else {
          startOverlayAndOpenMinecraft()
        }
      }
    }
    layout.addView(btnOverlay)

    btnPickFolder = createStyledButton().apply {
      text = "SELECT OPTIONS FOLDER (AUTO NAME)"
      styleButtonState(this, hasSavedFolderUri())
      setOnClickListener { openOptionsFolderPicker() }
    }
    layout.addView(btnPickFolder)

    setContentView(layout)
    refreshButtonsState()
    checkReadyAndRun()
  }

  override fun onResume() {
    super.onResume()
    refreshButtonsState()
    handler.postDelayed({ checkReadyAndRun() }, 250L)
  }

  override fun onDestroy() {
    handler.removeCallbacksAndMessages(null)
    super.onDestroy()
  }

  private fun hasSavedFolderUri(): Boolean {
    val saved = getSharedPreferences("mc_prefs", MODE_PRIVATE)
      .getString("options_tree_uri", null)
    return !saved.isNullOrEmpty()
  }

  private fun openOptionsFolderPicker() {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
      addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or
          Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
          Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
      )
    }
    try {
      @Suppress("DEPRECATION")
      startActivityForResult(intent, pickOptionsRequest)
    } catch (_: Exception) {
      Toast.makeText(this, "Cannot open folder picker", Toast.LENGTH_SHORT).show()
    }
  }

  @Deprecated("Deprecated in Java")
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    super.onActivityResult(requestCode, resultCode, data)
    if (requestCode == pickOptionsRequest && resultCode == RESULT_OK) {
      val treeUri: Uri? = data?.data
      if (treeUri != null) {
        val takeFlags = data.flags and
          (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
          contentResolver.takePersistableUriPermission(treeUri, takeFlags)
          getSharedPreferences("mc_prefs", MODE_PRIVATE)
            .edit()
            .putString("options_tree_uri", treeUri.toString())
            .apply()
          refreshButtonsState()
          Toast.makeText(this, "Folder saved", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
      }
    }
  }

  private fun checkReadyAndRun() {
    val allReady = hasStorageAccess() &&
      hasUsageStatsPermission() &&
      Settings.canDrawOverlays(this)

    if (allReady) {
      startService(Intent(this, OverlayService::class.java))
      if (!hasLaunchedMinecraft) {
        hasLaunchedMinecraft = true
        launchMinecraftNow()
      }
    }
  }

  private fun startOverlayAndOpenMinecraft() {
    startService(Intent(this, OverlayService::class.java))
    refreshButtonsState()
    if (hasStorageAccess() && hasUsageStatsPermission() && Settings.canDrawOverlays(this)) {
      hasLaunchedMinecraft = true
      launchMinecraftNow()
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
      setColor(if (done) Color.parseColor("#1E4620") else Color.parseColor("#2D3036"))
      cornerRadius = 10f * dp
      setStroke(
        (1.5f * dp).toInt(),
        if (done) Color.parseColor("#4CAF50") else Color.parseColor("#4A4F59")
      )
    }
  }

  private fun refreshButtonsState() {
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
      "✓ 3. OVERLAY READY & RUNNING"
    } else {
      "3. ALLOW OVERLAY & START"
    }
    styleButtonState(btnOverlay, overlayDone)

    val folderDone = hasSavedFolderUri()
    btnPickFolder.text = if (folderDone) {
      "✓ OPTIONS FOLDER SELECTED"
    } else {
      "SELECT OPTIONS FOLDER (AUTO NAME)"
    }
    styleButtonState(btnPickFolder, folderDone)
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
}
