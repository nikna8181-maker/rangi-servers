package com.rangi.servers

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val layout = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(48, 80, 48, 48)
    }

    val title = TextView(this).apply {
      text = "Minecraft Overlay Setup"
      textSize = 20f
    }
    layout.addView(title)

    val btnStorage = Button(this).apply {
      text = "1. Allow File Access"
      setOnClickListener { openStoragePermissionScreen() }
    }
    layout.addView(btnStorage)

    val btnUsage = Button(this).apply {
      text = "2. Allow Usage Access"
      setOnClickListener { openUsagePermissionScreen() }
    }
    layout.addView(btnUsage)

    val btnOverlay = Button(this).apply {
      text = "3. Allow Overlay & Start"
      setOnClickListener {
        if (!Settings.canDrawOverlays(this@MainActivity)) {
          openOverlayPermissionScreen()
        } else {
          startService(Intent(this@MainActivity, OverlayService::class.java))
        }
      }
    }
    layout.addView(btnOverlay)

    setContentView(layout)

    if (Settings.canDrawOverlays(this) && hasUsageStatsPermission()) {
      startService(Intent(this, OverlayService::class.java))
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
    try {
      startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    } catch (_: Exception) {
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
