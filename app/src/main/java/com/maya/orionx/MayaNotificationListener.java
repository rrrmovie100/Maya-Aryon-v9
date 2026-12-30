package com.maya.orionx;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.speech.tts.TextToSpeech;
import java.util.Locale;

public class MayaNotificationListener extends NotificationListenerService {
    static final java.util.List<String> recent = new java.util.concurrent.CopyOnWriteArrayList<>();
    private TextToSpeech tts;

    @Override
    public void onCreate() {
        super.onCreate();
        tts = new TextToSpeech(this, s -> { if (s == TextToSpeech.SUCCESS) tts.setLanguage(new Locale("bn", "BD")); });
    }

    @Override
    public void onNotificationPosted(StatusBarNotification n) {
        if (!MainActivity.unlocked(this)) return;
        if (n.isOngoing() || n.getPackageName().equals(getPackageName())) return;
        // Only the title is read, so message bodies and codes stay private.
        CharSequence title = n.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE);
        if (title == null) return;
        recent.add(0, title.toString());
        if (recent.size() > 5) recent.remove(5);
        if (getSharedPreferences("maya", 0).getBoolean("read", false))
            tts.speak("নতুন নোটিফিকেশন: " + title, TextToSpeech.QUEUE_ADD, null, "n");
    }

    @Override
    public void onDestroy() { tts.shutdown(); super.onDestroy(); }
}
