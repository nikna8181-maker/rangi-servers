package com.rangi.servers

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    companion object {
        const val MINECRAFT_PACKAGE = "com.mojang.minecraftpe"
        const val PREFS_NAME = "rangi_prefs"
        const val KEY_PLAYER_NAME = "player_name"
        const val KEY_RANK_TITLE = "rank_title"
        const val KEY_RANK_COLOR = "rank_color"

        val RANK_TITLES = arrayOf(
            "[Вип]",
            "[Премиум]",
            "[Креатив]",
            "[Модератор]",
            "[Админ]",
            "[Оператор]",
            "[OP]",
            "[Господин]",
            "[Создатель]",
            "[Владелец]",
            "[Властелин]",
            "[Спонсор]"
        )

        val RANK_COLORS = arrayOf(
            "#2ECC71",
            "#FF69B4",
            "#3498DB",
            "#00BFFF",
            "#FF8C00",
            "#E57373",
            "#FF0000",
            "#F48FB1",
            "#4FC3F7",
            "#1B5E20",
            "#D32F2F",
            "#1E88E5"
        )
    }

    private var selectedRankTitle: String? = null
    private var selectedRankColor: String = "#FFFFFF"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val etPlayerName = findViewById<EditText>(R.id.etPlayerName)
        val tvLivePlayerName = findViewById<TextView>(R.id.tvLivePlayerName)
        val btnSelectRank = findViewById<Button>(R.id.btnSelectRank)
        val tvSelectedRank = findViewById<TextView>(R.id.tvSelectedRank)
        val tvLoadingStatus = findViewById<TextView>(R.id.tvLoadingStatus)
        val btnStartLaunch = findViewById<Button>(R.id.btnStartLaunch)

        etPlayerName.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val name = s?.toString()?.trim().orEmpty()
                tvLivePlayerName.text = if (name.isEmpty()) "الاسم: ---" else "الاسم: $name"
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnSelectRank.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("اختيار الرتبة")
                .setItems(RANK_TITLES) { _, which ->
                    selectedRankTitle = RANK_TITLES[which]
                    selectedRankColor = RANK_COLORS[which]
                    tvSelectedRank.text = "الرتبة: $selectedRankTitle"
                    try {
                        tvSelectedRank.setTextColor(Color.parseColor(selectedRankColor))
                    } catch (_: IllegalArgumentException) {
                        tvSelectedRank.setTextColor(Color.WHITE)
                    }
                }
                .show()
        }

        btnStartLaunch.setOnClickListener {
            val playerName = etPlayerName.text.toString().trim()
            if (playerName.isEmpty()) {
                Toast.makeText(this, "اكتب اسم اللاعب أولاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (selectedRankTitle == null) {
                Toast.makeText(this, "اختر رتبة أولاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (!checkOverlayPermission()) {
                return@setOnClickListener
            }

            saveSelection(playerName, selectedRankTitle!!, selectedRankColor)
            tvLoadingStatus.text = "جاري التحميل..."
            launchMinecraft()
        }
    }

    private fun saveSelection(playerName: String, rankTitle: String, rankColor: String) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PLAYER_NAME, playerName)
            .putString(KEY_RANK_TITLE, rankTitle)
            .putString(KEY_RANK_COLOR, rankColor)
            .apply()
    }

    private fun checkOverlayPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "منح إذن الظهور فوق التطبيقات أولاً", Toast.LENGTH_SHORT).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return false
        }
        return true
    }

    private fun launchMinecraft() {
        val launchIntent = packageManager.getLaunchIntentForPackage(MINECRAFT_PACKAGE)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            Toast.makeText(this, "لعبة Minecraft غير مثبتة على الجهاز", Toast.LENGTH_SHORT).show()
        }
    }
}
