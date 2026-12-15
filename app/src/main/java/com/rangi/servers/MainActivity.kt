package com.rangi.servers

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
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
      text = "Overlay Setup"
      textSize = 20f
    }
    layout.addView(title)

    val btnStorage = Button(this).apply {
      text = "Allow File Access (Minecraft Name)"
      setOnClickListener { requestStorageAccess() }
    }
    layout.addView(btnStorage)

    val btnStart = Button(this).apply {
      text = "Start Overlay"
      setOnClickListener {
        if (Settings.canDrawOverlays(this@MainActivity)) {
          startService(Intent(this@MainActivity, OverlayService::class.java))
        } else {
          requestOverlayAccess()
        }
      }
    }
    layout.addView(btnStart)

    setContentView(layout)

    requestStorageAccess()
    if (!Settings.canDrawOverlays(this)) {
      requestOverlayAccess()
    } else {
      startService(Intent(this, OverlayService::class.java))
    }
  }

  private fun requestStorageAccess() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      if (!Environment.isExternalStorageManager()) {
        try {
          val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.parse("package:$packageName")
          }
          startActivity(intent)
        } catch (_: Exception) {
          try {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
          } catch (_: Exception) {
          }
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

  private fun requestOverlayAccess() {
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
