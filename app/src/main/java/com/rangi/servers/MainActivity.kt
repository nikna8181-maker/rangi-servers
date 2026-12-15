package com.rangi.servers

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    if (!Settings.canDrawOverlays(this)) {
      Toast.makeText(this, "Разреши показ поверх других окон", Toast.LENGTH_LONG).show()
      startActivity(
        Intent(
          Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
          Uri.parse("package:$packageName")
        )
      )
      finish()
      return
    }

    if (Build.VERSION.SDK_INT >= 33) {
      ActivityCompat.requestPermissions(
        this,
        arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
        1
      )
    }

    handle(intent)
  }

  override fun onNewIntent(i: Intent) {
    super.onNewIntent(i)
    handle(i)
  }

  private fun handle(i: Intent?) {
    startService(Intent(this, OverlayService::class.java))
    val uri = Uri.parse("minecraft://?addExternalServer=${Config.SERVER_NAME}|${Config.SERVER_ADDRESS}")
    try {
      startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.mojang.minecraftpe"))
    } catch (e: Exception) {
      Toast.makeText(this, "Minecraft не установлен", Toast.LENGTH_LONG).show()
    }
    finish()
  }
}
