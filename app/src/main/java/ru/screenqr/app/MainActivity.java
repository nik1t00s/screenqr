package ru.screenqr.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private static final int CAPTURE = 42;
    private TextView status;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.screen_background));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        content.setPadding(pad, pad, pad, pad);
        scroll.addView(content);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(scroll);
        text(content, "ScreenQR", 34);
        text(content, "QR с экрана этого телефона", 22);
        text(content, "Смотрите занятие как обычно. Когда появится QR-код, нажмите плавающую кнопку — и откройте найденную ссылку.", 17);
        status = text(content, "", 16);
        button(content, "1. Разрешить кнопку поверх окон", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException e) {
                status.setText("Откройте настройки приложения и разрешите показ поверх других приложений.");
            }
        });
        button(content, "2. Включить кнопку", v -> enable());
        button(content, "Выключить", v -> {
            stopService(new Intent(this, ScanService.class));
            status.postDelayed(this::refresh, 200);
        });
        text(content, "Как пользоваться", 22);
        text(content, "Разрешите системный захват экрана, затем вернитесь в браузер или МТС Линк. Кнопку QR можно перетаскивать. Нажмите ×, чтобы завершить работу. На Android 14 и новее выбирайте весь экран для переключения между приложениями.", 16);
        text(content, "На POCO / MIUI", 22);
        text(content, "Если кнопка не появляется, проверьте разрешение на всплывающие окна. Если система завершает приложение во время занятия, проверьте ограничения фоновой работы в настройках ScreenQR.", 16);
        text(content, "Кадры не сохраняются и не отправляются. Захват включён только во время работы кнопки; распознавание — по нажатию. Вход и отметка происходят на сайте учебной системы. ScreenQR не подтверждает успешную отметку.", 15);
    }

    private void enable() {
        if (ScanService.running) { status.setText("Кнопка уже включена. Вернитесь к вебинару."); return; }
        if (!Settings.canDrawOverlays(this)) {
            status.setText("Сначала разрешите показ поверх других приложений — шаг 1."); return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 43);
            // The capture prompt is launched after the notification prompt closes.
            return;
        }
        requestCapture();
    }

    private void requestCapture() {
        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
        startActivityForResult(manager.createScreenCaptureIntent(), CAPTURE);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 43) requestCapture();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != CAPTURE) return;
        if (result != RESULT_OK || data == null) {
            status.setText("Захват экрана не разрешён. Кнопка не включена."); return;
        }
        Intent service = new Intent(this, ScanService.class)
                .putExtra("resultCode", result).putExtra("captureData", data);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
            else startService(service);
            status.setText("Включаем кнопку. После её появления вернитесь к вебинару.");
        } catch (RuntimeException e) {
            status.setText("Не удалось начать захват. Попробуйте включить кнопку заново.");
        }
    }

    @Override protected void onResume() { super.onResume(); refresh(); }
    private void refresh() {
        if (status == null) return;
        status.setText(ScanService.running ? "Кнопка включена. Можно вернуться к вебинару."
                : "Кнопка выключена. " + (Settings.canDrawOverlays(this)
                ? "Разрешение поверх окон получено." : "Начните с разрешения поверх окон."));
    }
    private TextView text(LinearLayout parent, String value, int size) {
        TextView view = new TextView(this);
        view.setText(value); view.setTextSize(size); view.setTextColor(getColor(R.color.screen_text));
        view.setPadding(0, 14, 0, 14); parent.addView(view); return view;
    }
    private void button(LinearLayout parent, String label, View.OnClickListener action) {
        Button button = new Button(this); button.setText(label); button.setAllCaps(false);
        button.setOnClickListener(action); parent.addView(button);
    }
}
