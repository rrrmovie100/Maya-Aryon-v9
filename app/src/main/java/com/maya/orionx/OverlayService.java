package com.maya.orionx;

import android.app.*;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.*;
import android.view.*;
import android.widget.ImageView;
import org.json.JSONObject;

public class OverlayService extends Service {
    private static OverlayService instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ImageView bubble;

    static OverlayService getInstance() { return instance; }

    @Override
    public void onCreate() {
        instance = this;
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("overlay", "Maya Overlay", NotificationManager.IMPORTANCE_LOW));
        startForeground(2, new Notification.Builder(this, "overlay").setContentTitle("Maya Orion-X HUD")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).build());
        bubble = new ImageView(this);
        bubble.setImageResource(R.drawable.maya_icon);
        bubble.setOnClickListener(v -> startForegroundService(new Intent(this, VoiceLoopService.class).setAction("LISTEN")));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(150, 150,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.END;
        p.y = 260;
        getSystemService(WindowManager.class).addView(bubble, p);
        float[] from = new float[4];
        bubble.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                from[0] = e.getRawX(); from[1] = e.getRawY(); from[2] = p.x; from[3] = p.y;
            } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                p.x = (int) (from[2] - (e.getRawX() - from[0]));
                p.y = (int) (from[3] + (e.getRawY() - from[1]));
                getSystemService(WindowManager.class).updateViewLayout(v, p);
            } else if (e.getAction() == MotionEvent.ACTION_UP
                    && Math.hypot(e.getRawX() - from[0], e.getRawY() - from[1]) < 20) v.performClick();
            return true;
        });
    }

    private android.widget.TextView ticker;
    private final Runnable hide = () -> ticker.setVisibility(View.GONE);

    void show(String text) {
        main.post(() -> {
            if (ticker == null) {
                ticker = new android.widget.TextView(this);
                ticker.setTextColor(0xff7fe7ff);
                ticker.setBackgroundColor(0xdd020a24);
                ticker.setPadding(24, 16, 24, 16);
                ticker.setMaxLines(3);
                WindowManager.LayoutParams p = new WindowManager.LayoutParams(-1, -2,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                        PixelFormat.TRANSLUCENT);
                p.gravity = Gravity.BOTTOM;
                p.alpha = 0.8f;
                getSystemService(WindowManager.class).addView(ticker, p);
            }
            ticker.setText("MAYA ▸ " + text);
            ticker.setVisibility(View.VISIBLE);
            main.removeCallbacks(hide);
            main.postDelayed(hide, 5000);
        });
    }

    void setState(String s) { main.post(() -> bubble.setAlpha("idle".equals(s) ? 0.85f : 1f)); }

    private volatile AlertDialog asking;
    private volatile String askingText;

    // 0: nothing pending, 1: answered, 2: too risky for voice, needs a touch.
    int answer(boolean yes) {
        AlertDialog d = asking;
        if (d == null) return 0;
        if (yes && askingText.matches("(?is).*(pay|send|delete|remove|buy|order|allow|install|transfer|password|পাঠা|পেমেন্ট|মুছ|ডিলিট|কিন|অনুমতি|পাসওয়ার্ড).*")) return 2;
        asking = null;
        main.post(() -> d.getButton(yes ? AlertDialog.BUTTON_POSITIVE : AlertDialog.BUTTON_NEGATIVE).performClick());
        return 1;
    }

    void showConfirmation(JSONObject step) {
        main.post(() -> {
            AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("অনুমতি প্রয়োজন")
                    .setMessage(step.optString("action") + ": " + step.optString("text"))
                    .setPositiveButton("হ্যাঁ, চালান", (x, w) -> main.postDelayed(() -> {
                        MayaAccessibilityService acc = MayaAccessibilityService.getInstance();
                        if (acc != null) acc.execute(step);
                        MainActivity a = MainActivity.getInstance();
                        if (a != null) a.call("onConfirm", "yes");
                    }, 500))
                    .setNegativeButton("বাতিল", (x, w) -> {
                        MainActivity a = MainActivity.getInstance();
                        if (a != null) a.call("onConfirm", "no");
                    })
                    .create();
            d.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
            d.setOnDismissListener(x -> { if (asking == d) asking = null; });
            askingText = step.optString("text");
            asking = d;
            d.show();
        });
    }

    @Override
    public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (ticker != null) getSystemService(WindowManager.class).removeView(ticker);
        getSystemService(WindowManager.class).removeView(bubble);
        instance = null;
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
