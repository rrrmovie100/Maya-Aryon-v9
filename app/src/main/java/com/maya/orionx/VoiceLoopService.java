package com.maya.orionx;

import android.app.*;
import android.content.Intent;
import android.os.*;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import java.util.ArrayList;
import java.util.Locale;

public class VoiceLoopService extends Service implements RecognitionListener {
    static boolean running;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    private boolean ready, awake; private long until; private boolean loop;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String pending;
    private boolean live; // already listening while speaking

    // Voice barge-in needs a headset, otherwise the mic hears Maya herself.
    private boolean headset() {
        for (android.media.AudioDeviceInfo d : getSystemService(android.media.AudioManager.class)
                .getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            if (t == 3 || t == 4 || t == 8 || t == 22) return true;
        }
        return false;
    }
    private PowerManager.WakeLock wake;

    @Override
    public void onCreate() {
        running = true;
        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maya:voice");
        wake.setReferenceCounted(false);
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("voice", "Maya Voice", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "voice").setContentTitle("Maya Orion-X Voice")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .addAction(new Notification.Action.Builder(null, "বন্ধ করুন", PendingIntent.getService(this, 0,
                        new Intent(this, VoiceLoopService.class).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)).build())
                .build());
        tts = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS) return;
            tts.setLanguage(new Locale("bn", "BD"));
            ready = true;
            tts.setPitch(1.2f);
            tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                public void onStart(String id) {
                    if (!live && loop && headset()) { live = true; main.post(VoiceLoopService.this::listen); }
                }
                public void onDone(String id) { if ("maya".equals(id) && !live) again(); }
                public void onError(String id) { again(); }
            });
            if (pending != null) say(pending);
        });
    }

    private void say(String text) {
        android.content.SharedPreferences s = getSharedPreferences("maya", 0);
        tts.setPitch(s.getFloat("pitch", 1.2f));
        tts.setSpeechRate(s.getFloat("rate", 1f));
        Locale locale = Locale.forLanguageTag(s.getString("lang", "bn-BD"));
        tts.setLanguage(locale);
        try {
            java.util.List<String> names = new ArrayList<>();
            for (android.speech.tts.Voice x : tts.getVoices())
                if (x.getLocale().getLanguage().equals(locale.getLanguage())) names.add(x.getName());
            java.util.Collections.sort(names);
            int pick = s.getInt("voice", -1);
            if (pick >= 0 && !names.isEmpty())
                for (android.speech.tts.Voice x : tts.getVoices())
                    if (x.getName().equals(names.get(pick % names.size()))) tts.setVoice(x);
        } catch (Exception ignored) { }
        live = false;
        // Queue by sentence; only the last one (id "maya") restarts listening.
        String[] parts = text.split("(?<=[।?!\\n])|(?<=\\. )");
        for (int n = 0; n < parts.length; n++)
            tts.speak(parts[n], n == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, n == parts.length - 1 ? "maya" : "part"); }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i == null) return START_NOT_STICKY;
        wake.acquire(30 * 60 * 1000L); // renewed on each command, so it cannot drain forever
        if ("STOP".equals(i.getAction())) stopSelf();
        else if ("SPEAK".equals(i.getAction())) {
            String text = i.getStringExtra("text");
            main.removeCallbacksAndMessages(null);
            if (recognizer != null) recognizer.cancel();
            if (ready) say(text); else pending = text;
        } else {
            if (ready) tts.stop(); // tap to interrupt
            awake = true; until = System.currentTimeMillis() + 60000;
            loop = true; listen();
        }
        return START_NOT_STICKY;
    }

    private void listen() {
        if (!MainActivity.canChat(this)) { stopSelf(); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return;
        if (recognizer != null) recognizer.destroy();
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(this);
        recognizer.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, getSharedPreferences("maya", 0).getString("lang", "bn-BD"))
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, getSharedPreferences("maya", 0).getBoolean("offline", false)));
    }

    private void again() { if (!loop) return;
        main.removeCallbacksAndMessages(null);
        main.postDelayed(this::listen, 300);
    }

    @Override
    public void onResults(Bundle b) {
        ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String said = list == null || list.isEmpty() ? "" : list.get(0);
        String command = said.replaceFirst("(?i)^\\s*(হেই\\s*|hey\\s*)?(মায়া|maya|माया|مايا|マヤ|玛雅|Майя|майя)[,\\s]*", "");
        boolean called = !command.equals(said);
        if (!called && System.currentTimeMillis() > until) { again(); return; }
        if (command.trim().isEmpty()) { awake = true; until = System.currentTimeMillis() + 60000; say("জি, বলুন।"); return; }
        awake = true; until = System.currentTimeMillis() + 60000;
        MainActivity a = MainActivity.getInstance();
        if (a != null) a.call("onNativeTranscript", command);
        again();
    }

    @Override public void onError(int e) {
        if (e != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) again();
    }
    public void onReadyForSpeech(Bundle b) { }
    public void onBeginningOfSpeech() { if (live && tts.isSpeaking()) tts.stop(); }
    public void onRmsChanged(float f) { }
    public void onBufferReceived(byte[] b) { }
    public void onEndOfSpeech() { }
    public void onPartialResults(Bundle b) { }
    public void onEvent(int t, Bundle b) { }

    @Override
    public void onDestroy() {
        running = false;
        if (wake.isHeld()) wake.release();
        main.removeCallbacksAndMessages(null);
        if (recognizer != null) recognizer.destroy();
        tts.shutdown();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
