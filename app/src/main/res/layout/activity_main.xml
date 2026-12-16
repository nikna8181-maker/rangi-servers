package com.rangi.servers;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    private static final String MINECRAFT_PACKAGE = "com.mojang.minecraftpe";

    private static final String[] RANK_TITLES = {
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
    };

    private static final String[] RANK_COLORS = {
        "#2ECC71", // أخضر
        "#FF69B4", // وردي
        "#3498DB", // أزرق
        "#00BFFF", // أزرق ناصع
        "#FF8C00", // برتقالي
        "#E57373", // أحمر بارد
        "#FF0000", // ناصع أحمر
        "#F48FB1", // وردي
        "#4FC3F7", // أزرق بارد
        "#1B5E20", // أخضر داكن
        "#D32F2F", // أحمر
        "#1E88E5"  // أزرق
    };

    private String selectedRankTitle = null;
    private String selectedRankColor = "#FFFFFF";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        EditText etPlayerName = findViewById(R.id.etPlayerName);
        TextView tvLivePlayerName = findViewById(R.id.tvLivePlayerName);
        Button btnSelectRank = findViewById(R.id.btnSelectRank);
        TextView tvSelectedRank = findViewById(R.id.tvSelectedRank);
        TextView tvLoadingStatus = findViewById(R.id.tvLoadingStatus);
        Button btnStartLaunch = findViewById(R.id.btnStartLaunch);

        etPlayerName.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String name = s != null ? s.toString().trim() : "";
                tvLivePlayerName.setText(name.isEmpty() ? "الاسم: ---" : "الاسم: " + name);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        btnSelectRank.setOnClickListener(v -> {
            new AlertDialog.Builder(this)
                .setTitle("اختيار الرتبة")
                .setItems(RANK_TITLES, (dialog, which) -> {
                    selectedRankTitle = RANK_TITLES[which];
                    selectedRankColor = RANK_COLORS[which];
                    tvSelectedRank.setText("الرتبة: " + selectedRankTitle);
                    tvSelectedRank.setTextColor(Color.parseColor(selectedRankColor));
                })
                .show();
        });

        btnStartLaunch.setOnClickListener(v -> {
            String playerName = etPlayerName.getText().toString().trim();
            if (playerName.isEmpty()) {
                Toast.makeText(this, "اكتب اسم اللاعب أولاً", Toast.LENGTH_SHORT).show();
                return;
            }
            if (selectedRankTitle == null) {
                Toast.makeText(this, "اختر رتبة أولاً", Toast.LENGTH_SHORT).show();
                return;
            }

            if (!checkPermissionsAndOpenSettings()) {
                return;
            }

            tvLoadingStatus.setText("جاري التحميل...");
            launchMinecraft();
        });
    }

    private boolean checkPermissionsAndOpenSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "منح إذن الظهور فوق التطبيقات أولاً", Toast.LENGTH_SHORT).show();
            Intent intent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())
            );
            startActivity(intent);
            return false;
        }
        return true;
    }

    private void launchMinecraft() {
        Intent launchIntent = getPackageManager().getLaunchIntentForPackage(MINECRAFT_PACKAGE);
        if (launchIntent != null) {
            startActivity(launchIntent);
        } else {
            Toast.makeText(this, "لعبة Minecraft غير مثبتة على الجهاز", Toast.LENGTH_SHORT).show();
        }
    }
}
