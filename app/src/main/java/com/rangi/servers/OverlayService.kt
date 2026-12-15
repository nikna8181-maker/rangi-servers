package com.rangi.servers

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class OverlayService : Service() {
  private var box: LinearLayout? = null
  private var btn: Button? = null
  private var recording = false

  override fun attachBaseContext(newBase: Context) {
    val config = Configuration(newBase.resources.configuration)
    config.setLocale(Locale.JAPANESE)
    super.attachBaseContext(newBase.createConfigurationContext(config))
  }

  override fun onBind(i: Intent?): IBinder? = null

  override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
    if (box != null) return START_STICKY
    val wm = getSystemService(WINDOW_SERVICE) as WindowManager
    val dp = resources.displayMetrics.density
    box = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      val p = (12 * dp).toInt(); setPadding(p, p, p, p)
      background = GradientDrawable().apply {
        setColor(0x99000000.toInt()); cornerRadius = 12 * dp
      }
    }
    val ranks = listOf(
      "Вип" to "#55FF55", "Премиум" to "#FFAA00", "Креатив" to "#FF55FF",
      "Модератор" to "#5555FF", "Админ" to "#FF5555",
      "Оператор" to "#AA0000", "Господин" to "#AA00AA")
    ranks.forEachIndexed { idx, (name, color) ->
      box!!.addView(TextView(this).apply {
        text = if (idx == 0) name else "> $name"
        setTextColor(Color.parseColor(color))
        textSize = 14f; typeface = Typeface.DEFAULT_BOLD
      })
    }
    btn = Button(this).apply {
      text = "同意する"
      setOnClickListener {
        if (!recording) {
          startActivity(Intent(this@OverlayService, MainActivity::class.java)
            .putExtra("consent", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
          recording = true
          text = "停止"
          setBackgroundColor(Color.RED)
        } else {
          startService(Intent(this@OverlayService, RecorderService::class.java)
            .setAction(RecorderService.ACTION_STOP))
          recording = false
          text = "同意する"; setBackgroundColor(Color.LTGRAY)
        }
      }
    }
    box!!.addView(btn)
    val lp = WindowManager.LayoutParams(
      WindowManager.LayoutParams.WRAP_CONTENT,
      WindowManager.LayoutParams.WRAP_CONTENT,
      WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
      PixelFormat.TRANSLUCENT).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
    wm.addView(box, lp)
    return START_STICKY
  }

  override fun onDestroy() {
    box?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
    box = null
    super.onDestroy()
  }
}
