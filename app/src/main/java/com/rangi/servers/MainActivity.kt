package com.rangi.servers

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

  private val projLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult()) { r ->
    if (r.resultCode == Activity.RESULT_OK && r.data != null) {
      val i = Intent(this, RecorderService::class.java)
        .putExtra("code", r.resultCode).putExtra("data", r.data)
      ContextCompat.startForegroundService(this, i)
    }
    finish()
  }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    if (!Settings.canDrawOverlays(this)) {
      Toast.makeText(this, "Разреши показ поверх других окон", Toast.LENGTH_LONG).show()
      startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:$packageName")))
      finish(); return
    }
    val perms = mutableListOf(android.Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= 33) perms.add(android.Manifest.permission.POST_NOTIFICATIONS)
    ActivityCompat.requestPermissions(this, perms.toTypedArray(), 1)
    handle(intent)
  }

  override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }

  private fun handle(i: Intent?) {
    if (i?.getBooleanExtra("consent", false) == true) {
      val mpm = getSystemService(MediaProjectionManager::class.java)
      projLauncher.launch(mpm.createScreenCaptureIntent())
      return
    }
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
