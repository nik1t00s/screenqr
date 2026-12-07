package ru.screenqr.app;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.*;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;

public final class ScanService extends Service {
    public static volatile boolean running;
    private static final String STOP = "ru.screenqr.app.STOP";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private WindowManager windows;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private LinearLayout overlay;
    private WindowManager.LayoutParams placement;
    private Button scanButton;
    private boolean busy, destroyed, awaitingFrame;
    private int width, height, density, generation;
    private final Runnable timeout = () -> {
        if (busy && awaitingFrame) finishScan(Collections.emptyList(),
                "Не удалось получить кадр. Откройте вебинар; возможно, приложение запрещает захват.");
    };

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override public void onStop() { stopSelf(); }
        @Override public void onCapturedContentResize(int w, int h) { resize(w, h); }
    };

    @Override public void onCreate() {
        super.onCreate(); windows = getSystemService(WindowManager.class);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (running || projection != null) return START_NOT_STICKY;
        Intent permission = intent.getParcelableExtra("captureData");
        if (permission == null || !Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY; }
        try {
            startNotice();
            projection = getSystemService(MediaProjectionManager.class)
                    .getMediaProjection(intent.getIntExtra("resultCode", Activity.RESULT_CANCELED), permission);
            if (projection == null) { stopSelf(); return START_NOT_STICKY; }
            projection.registerCallback(projectionCallback, main);
            DisplayMetrics metrics = new DisplayMetrics();
            windows.getDefaultDisplay().getRealMetrics(metrics);
            density = metrics.densityDpi;
            setDimensions(metrics.widthPixels, metrics.heightPixels);
            reader = newReader();
            // A single virtual display per consent session. Surface is attached only for a scan.
            display = projection.createVirtualDisplay("ScreenQR", width, height, density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, main);
            createOverlay(); running = true;
        } catch (RuntimeException e) {
            Toast.makeText(this, "Не удалось включить кнопку. Проверьте разрешения и попробуйте снова.", Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startNotice() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26)
            manager.createNotificationChannel(new NotificationChannel("capture", "Кнопка QR", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ScanService.class).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 2, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "capture") : new Notification.Builder(this);
        Notification notification = builder.setContentTitle("ScreenQR включён")
                .setContentText("Нажмите QR поверх вебинара. Захват экрана активен.")
                .setSmallIcon(ru.screenqr.app.R.drawable.ic_qr).setOngoing(true)
                .setContentIntent(open).addAction(new Notification.Action.Builder(null, "Выключить", stop).build()).build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else startForeground(1, notification);
    }

    private void setDimensions(int w, int h) {
        float scale = Math.min(1f, 1920f / Math.max(w, h));
        width = Math.max(1, Math.round(w * scale)); height = Math.max(1, Math.round(h * scale));
    }
    private ImageReader newReader() {
        ImageReader next = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        next.setOnImageAvailableListener(this::onFrame, main); return next;
    }
    private void resize(int w, int h) {
        if (destroyed || display == null) return;
        int previousW = width, previousH = height;
        setDimensions(w, h);
        if (width == previousW && height == previousH) return;
        display.setSurface(null);
        if (reader != null) reader.close();
        reader = newReader(); display.resize(width, height, density);
        if (awaitingFrame) display.setSurface(reader.getSurface());
        clampPosition();
    }
    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (Build.VERSION.SDK_INT < 34) {
            DisplayMetrics metrics = new DisplayMetrics(); windows.getDefaultDisplay().getRealMetrics(metrics);
            resize(metrics.widthPixels, metrics.heightPixels);
        }
        main.post(this::clampPosition);
    }

    @android.annotation.SuppressLint("RtlHardcoded") // Dragging and clamping use absolute screen coordinates.
    private void createOverlay() {
        overlay = new LinearLayout(this); overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setPadding(dp(6), dp(6), dp(6), dp(6));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(239, 245, 255)); background.setCornerRadius(dp(22));
        background.setStroke(dp(1), Color.rgb(190, 209, 245)); overlay.setBackground(background);
        overlay.setElevation(dp(8));
        placement = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        placement.gravity = Gravity.TOP | Gravity.LEFT; placement.x = dp(12); placement.y = dp(160);
        compact(); windows.addView(overlay, placement);
    }
    private Button action(String label, Runnable task) {
        Button button = new Button(this); button.setText(label); button.setTextSize(15); button.setAllCaps(false);
        button.setTextColor(Color.rgb(24, 55, 105)); button.setMinHeight(dp(48));
        button.setOnClickListener(v -> task.run()); return button;
    }
    private void compact() {
        overlay.removeAllViews();
        scanButton = action("QR", this::scan);
        scanButton.setContentDescription("Считать QR с экрана. Перетащите для перемещения.");
        installDrag(scanButton); overlay.addView(scanButton);
        overlay.addView(action("×", this::stopSelf));
        placement.width = WindowManager.LayoutParams.WRAP_CONTENT;
        if (overlay.isAttachedToWindow()) { windows.updateViewLayout(overlay, placement); main.post(this::clampPosition); }
    }

    private void installDrag(View handle) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            float startX, startY; int oldX, oldY; boolean dragged;
            @Override public boolean onTouch(View view, android.view.MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = event.getRawX(); startY = event.getRawY(); oldX = placement.x; oldY = placement.y;
                        dragged = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - startX, dy = event.getRawY() - startY;
                        if (Math.hypot(dx, dy) > ViewConfiguration.get(ScanService.this).getScaledTouchSlop()) dragged = true;
                        if (dragged) { placement.x = oldX + Math.round(dx); placement.y = oldY + Math.round(dy); clampPosition(); }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) view.performClick(); return true;
                    case MotionEvent.ACTION_CANCEL: return true;
                    default: return false;
                }
            }
        });
    }
    private void clampPosition() {
        if (overlay == null || !overlay.isAttachedToWindow()) return;
        DisplayMetrics metrics = new DisplayMetrics(); windows.getDefaultDisplay().getMetrics(metrics);
        placement.x = Math.max(0, Math.min(placement.x, Math.max(0, metrics.widthPixels - overlay.getWidth())));
        placement.y = Math.max(0, Math.min(placement.y, Math.max(0, metrics.heightPixels - overlay.getHeight())));
        windows.updateViewLayout(overlay, placement);
    }

    private void scan() {
        if (busy || destroyed) return;
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        busy = true; awaitingFrame = true; generation++;
        overlay.setVisibility(View.INVISIBLE);
        main.postDelayed(() -> {
            if (destroyed || !busy || !awaitingFrame) return;
            try { display.setSurface(reader.getSurface()); main.postDelayed(timeout, 4000); }
            catch (RuntimeException e) { finishScan(Collections.emptyList(), "Захват остановлен. Выключите и включите кнопку заново."); }
        }, 180);
    }

    private void onFrame(ImageReader source) {
        if (source != reader || destroyed) return;
        Image image = null;
        try {
            image = source.acquireLatestImage();
            if (image == null || !awaitingFrame || destroyed) return;
            awaitingFrame = false; main.removeCallbacks(timeout); display.setSurface(null);
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int w = image.getWidth(), h = image.getHeight();
            int[] pixels = new int[w * h];
            int rowStride = plane.getRowStride(), pixelStride = plane.getPixelStride();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int index = y * rowStride + x * pixelStride;
                    pixels[y * w + x] = 0xff000000 | ((buffer.get(index) & 255) << 16)
                            | ((buffer.get(index + 1) & 255) << 8) | (buffer.get(index + 2) & 255);
                }
            }
            final int token = generation;
            decoder.execute(() -> {
                List<String> values = Collections.emptyList();
                try {
                    values = QrDecoder.decode(w, h, pixels);
                    if (values.isEmpty()) {
                        Bitmap original = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
                        try {
                            Bitmap smaller = Bitmap.createScaledBitmap(original, Math.max(1, w / 2), Math.max(1, h / 2), true);
                            try {
                                int[] reduced = new int[smaller.getWidth() * smaller.getHeight()];
                                smaller.getPixels(reduced, 0, smaller.getWidth(), 0, 0, smaller.getWidth(), smaller.getHeight());
                                try { values = QrDecoder.decode(smaller.getWidth(), smaller.getHeight(), reduced); }
                                finally { Arrays.fill(reduced, 0); }
                            } finally { if (smaller != original) smaller.recycle(); }
                        } finally { original.recycle(); }
                    }
                    List<String> result = values;
                    main.post(() -> { if (!destroyed && token == generation) finishScan(result, null); });
                } catch (RuntimeException e) {
                    main.post(() -> { if (!destroyed && token == generation) finishScan(Collections.emptyList(), "Не удалось обработать кадр. Попробуйте ещё раз."); });
                } finally { Arrays.fill(pixels, 0); }
            });
        } catch (RuntimeException e) {
            finishScan(Collections.emptyList(), "Не удалось прочитать экран. Попробуйте включить кнопку заново.");
        } finally { if (image != null) image.close(); }
    }

    private void finishScan(List<String> values, String error) {
        if (destroyed || overlay == null) return;
        busy = false; awaitingFrame = false; main.removeCallbacks(timeout);
        if (display != null) display.setSurface(null);
        overlay.setVisibility(View.VISIBLE);
        LinkedHashSet<String> links = new LinkedHashSet<>();
        for (String value : values) if (SafeLink.isAllowed(value)) links.add(value);
        if (links.isEmpty()) {
            String message = error != null ? error : values.isEmpty()
                    ? "QR не найден. Увеличьте трансляцию и попробуйте снова. Защищённое окно может запрещать захват."
                    : "QR найден, но не содержит поддерживаемой веб-ссылки.";
            showCard(message, Collections.emptySet());
        } else showCard(links.size() == 1 ? "Ссылка найдена" : "Найдено несколько ссылок — выберите нужную", links);
    }
    private void showCard(String message, Set<String> links) {
        overlay.removeAllViews();
        ScrollView scroll = new ScrollView(this);
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
        TextView heading = new TextView(this); heading.setText(message); heading.setTextSize(17);
        heading.setTextColor(Color.rgb(24, 38, 64)); heading.setPadding(dp(10), dp(8), dp(10), dp(8));
        installDrag(heading); card.addView(heading);
        int count = 0;
        for (String link : links) {
            if (++count > 8) break;
            TextView address = new TextView(this); address.setText(link); address.setTextSize(14);
            address.setTextColor(Color.rgb(24, 38, 64)); address.setPadding(dp(10), dp(8), dp(10), dp(8)); card.addView(address);
            card.addView(action("Открыть в браузере", () -> openLink(link)));
        }
        card.addView(action("Вернуться к кнопке QR", this::compact));
        card.addView(action("Выключить ScreenQR", this::stopSelf));
        scroll.addView(card);
        DisplayMetrics metrics = new DisplayMetrics(); windows.getDefaultDisplay().getMetrics(metrics);
        overlay.addView(scroll, new LinearLayout.LayoutParams(Math.min(dp(320), metrics.widthPixels - dp(32)),
                Math.min(dp(400), metrics.heightPixels - dp(80))));
        windows.updateViewLayout(overlay, placement); main.post(this::clampPosition);
    }
    private void openLink(String link) {
        if (!SafeLink.isAllowed(link)) return;
        try {
            Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse(link))
                    .addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(browser); compact();
        } catch (RuntimeException e) {
            Toast.makeText(this, "Не удалось открыть ссылку. Проверьте наличие браузера.", Toast.LENGTH_LONG).show();
        }
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() {
        destroyed = true; running = false; generation++; main.removeCallbacksAndMessages(null);
        if (overlay != null && overlay.isAttachedToWindow()) windows.removeView(overlay);
        if (display != null) display.release();
        if (reader != null) reader.close();
        if (projection != null) { projection.unregisterCallback(projectionCallback); projection.stop(); }
        decoder.shutdownNow(); stopForeground(true); super.onDestroy();
    }
}
