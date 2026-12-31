package com.maya.orionx;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import org.json.JSONObject;
import java.util.Scanner;

public class MainActivity extends Activity {
    private static MainActivity instance;
    private WebView web;

    static MainActivity getInstance() { return instance; }

    static boolean unlocked(android.content.Context c) {
        return c.getSharedPreferences("maya", 0).getBoolean("unlocked", false);
    }

    // Free version: a 10 minute window each day, starting at first use.
    static boolean canChat(android.content.Context c) {
        if (unlocked(c)) return true;
        android.content.SharedPreferences p = c.getSharedPreferences("maya", 0);
        String today = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        if (!today.equals(p.getString("day", ""))) p.edit().putString("day", today).putLong("start", System.currentTimeMillis()).apply();
        return System.currentTimeMillis() - p.getLong("start", 0) < 600000;
    }

    private boolean locked() {
        if (unlocked(this)) return false;
        notice("এই ফিচারের জন্য পাসওয়ার্ড দিন।");
        return true;
    }

    // Settings pages hide the log, so also show a toast.
    private void notice(String text) {
        call("onStatus", text);
        runOnUiThread(() -> android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show());
    }

    private void appSettings() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != 102 || results.length == 0) return;
        for (int r : results) {
            if (r != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                // After repeated denial Android shows no dialog, so send the user to App info.
                notice("অনুমতি মেলেনি। Permissions-এ গিয়ে চালু করুন।");
                appSettings();
                return;
            }
        }
        notice("কল ও কন্টাক্ট অনুমতি চালু আছে।");
    }

    private String number(String name) {
        if (name.matches("[+0-9 -]{3,}")) return name;
        if (checkSelfPermission("android.permission.READ_CONTACTS") != 0) return null;
        try (android.database.Cursor r = getContentResolver().query(
                android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI, new String[]{"data1"},
                "display_name LIKE ?", new String[]{"%" + name.trim() + "%"}, null)) {
            return r != null && r.moveToFirst() ? r.getString(0) : null;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        instance = this;
        requestPermissions(new String[]{"android.permission.RECORD_AUDIO", "android.permission.POST_NOTIFICATIONS"}, 101);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "MayaBridge");
        setContentView(web);
        web.loadUrl("file:///android_asset/web/index.html");
    }

    @Override
    protected void onDestroy() { instance = null; super.onDestroy(); }

    void call(String function, String value) {
        runOnUiThread(() -> web.evaluateJavascript("window." + function + "(" + JSONObject.quote(value) + ")", null));
    }

    private void voice(String action, String text) {
        if (!canChat(this)) return;
        if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0) {
            requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 101);
            return;
        }
        try {
            startForegroundService(new Intent(this, VoiceLoopService.class).setAction(action).putExtra("text", text));
        } catch (Exception e) {
            // Android can refuse to start the microphone from the background.
            call("onStatus", "মাইক চালু করতে অ্যাপটি একবার খুলুন।");
        }
    }

    private String shareTarget, shareCaption;

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        if (request == 7 || request == 9) {
            getContentResolver().takePersistableUriPermission(data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        if (request == 9) {
            music = data.getData();
            call("onStatus", "মিউজিক বাছা হয়েছে।");
        } else if (request == 7) {
            video = data.getData();
            call("onStatus", "ভিডিও বাছা হয়েছে।");
        } else if (request == 8) {
            try (java.io.InputStream in = getContentResolver().openInputStream(data.getData())) {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = 4;
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                android.graphics.BitmapFactory.decodeStream(in, null, o)
                        .compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out);
                call("onImage", android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP));
            } catch (Exception e) { call("onStatus", "ছবি পড়া যায়নি"); }
        }
    }

    private Uri video, music;

    private void pick(String type, int code) {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type), code);
    }

    private void background(java.util.concurrent.Callable<String> job) {
        call("onStatus", "কাজ চলছে, অ্যাপ খোলা রাখুন…");
        new Thread(() -> {
            try { call("onStatus", job.call()); }
            catch (Exception e) { call("onStatus", "ব্যর্থ: " + e.getMessage()); }
        }).start();
    }

    public class Bridge {
        @JavascriptInterface public String readScreen() {
            MayaAccessibilityService acc = MayaAccessibilityService.getInstance();
            return acc == null || !unlocked(MainActivity.this) ? "" : acc.readScreen();
        }
        @JavascriptInterface public void device(String what) {
            if (locked()) return;
            try {
                if (what.startsWith("torch")) {
                    android.hardware.camera2.CameraManager c = getSystemService(android.hardware.camera2.CameraManager.class);
                    c.setTorchMode(c.getCameraIdList()[0], what.equals("torchOn"));
                } else {
                    getSystemService(android.media.AudioManager.class).adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                            what.equals("volumeUp") ? 1 : -1, android.media.AudioManager.FLAG_SHOW_UI);
                }
            } catch (Exception e) { call("onStatus", "করা যায়নি"); }
        }
        @JavascriptInterface public void toggleVoice() {
            if (VoiceLoopService.running) {
                stopService(new Intent(MainActivity.this, VoiceLoopService.class));
                call("onStatus", "ভয়েস বন্ধ।");
            } else {
                voice("LISTEN", null);
                call("onStatus", "ভয়েস চালু।");
            }
        }
        @JavascriptInterface public void setLanguage(String tag) {
            getSharedPreferences("maya", 0).edit().putString("lang", tag).putInt("voice", -1).apply();
        }
        @JavascriptInterface public void nextVoice() {
            android.content.SharedPreferences p = getSharedPreferences("maya", 0);
            p.edit().putInt("voice", p.getInt("voice", -1) + 1).apply();
        }
        @JavascriptInterface public void openUrl(String url) {
            if (locked() || !url.startsWith("https://")) return;
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e) { call("onStatus", "খোলা যায়নি"); }
        }
        @JavascriptInterface public void setOffline(boolean on) {
            getSharedPreferences("maya", 0).edit().putBoolean("offline", on).apply();
        }
        @JavascriptInterface public void quiet(boolean stop) {
            stopService(new Intent(MainActivity.this, VoiceLoopService.class));
            if (!stop) voice("LISTEN", null);
        }
        @JavascriptInterface public void openScreen(String action) {
            try { startActivity(new Intent(action)); }
            catch (Exception e) { call("onStatus", "এই ফোনে পর্দাটি খোলা যায়নি"); }
        }
        @JavascriptInterface public String getNotifications() {
            return unlocked(MainActivity.this) ? String.join("। ", MayaNotificationListener.recent) : "";
        }
        @JavascriptInterface public void progress(String text) {
            OverlayService os = OverlayService.getInstance();
            if (os != null) os.show(text);
        }
        @JavascriptInterface public boolean isUnlocked() { return unlocked(MainActivity.this); }
        @JavascriptInterface public boolean canChat() { return MainActivity.canChat(MainActivity.this); }
        @JavascriptInterface public boolean unlock(String password) {
            try {
                byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(password.getBytes("UTF-8"));
                if (!String.format("%064x", new java.math.BigInteger(1, d)).equals("f78c947a45e6b671535804de2423b5f0566cb04cb8d35205a84efd8ce3c899ae")) return false;
                getSharedPreferences("maya", 0).edit().putBoolean("unlocked", true).apply();
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public void askPermissions() {
            requestPermissions(new String[]{"android.permission.CALL_PHONE",
                    "android.permission.ANSWER_PHONE_CALLS", "android.permission.READ_CONTACTS"}, 102);
        }
        @JavascriptInterface public void configure(float pitch, float rate, boolean read) {
            getSharedPreferences("maya", 0).edit().putFloat("pitch", pitch).putFloat("rate", rate).putBoolean("read", read).apply();
        }
        @JavascriptInterface public void openNotificationAccess() {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }
        @JavascriptInterface public void pickVideo() {
            if (locked()) return; pick("video/*", 7); }
        @JavascriptInterface public void pickImage() {
            if (locked()) return; pick("image/*", 8); }
        @JavascriptInterface public void shareVideo(String target, String caption) {
            if (locked()) return;
            if (video == null) { call("onStatus", "আগে ভিডিও বাছুন"); return; }
            getSystemService(android.content.ClipboardManager.class)
                    .setPrimaryClip(android.content.ClipData.newPlainText("caption", caption));
            try {
                startActivity(new Intent(Intent.ACTION_SEND).setType("video/*").setPackage(target)
                        .putExtra(Intent.EXTRA_STREAM, video).putExtra(Intent.EXTRA_TEXT, caption)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            } catch (Exception e) { call("onStatus", "অ্যাপটি পাওয়া যায়নি"); }
        }
        @JavascriptInterface public void pickMusic() {
            if (locked()) return;
            pick("audio/*", 9);
        }
        @JavascriptInterface public void edit(int from, int to, boolean mute, boolean reel, boolean gray, String text) {
            if (locked()) return;
            if (video == null || android.os.Build.VERSION.SDK_INT < 29) {
                call("onStatus", "আগে ভিডিও বাছুন (Android 10+)");
                return;
            }
            call("onStatus", "এডিট চলছে, অ্যাপ খোলা রাখুন…");
            runOnUiThread(() -> Editor.run(MainActivity.this, video, music, from, to, mute, reel, gray, text, (result, message) -> {
                if (result != null) video = result;
                call("onStatus", message);
            }));
        }
        @JavascriptInterface public void plan(double at, String id, String secret, String refresh, String title, String desc, String privacy) {
            if (locked()) return;
            if (video == null || id.isEmpty() || refresh.isEmpty() || title.isEmpty()) {
                call("onStatus", "ভিডিও, Client ID, refresh token ও টাইটেল দিন");
                return;
            }
            runOnUiThread(() -> new android.app.AlertDialog.Builder(MainActivity.this)
                    .setTitle("সময় ধরে পোস্ট (" + privacy + ")?").setMessage(title)
                    .setNegativeButton("বাতিল", null)
                    .setPositiveButton("হ্যাঁ", (d, w) -> {
                        UploadWorker.plan(MainActivity.this, (long) at, video, id, secret, refresh, title, desc, privacy);
                        call("onStatus", "পোস্ট নির্ধারণ হয়েছে।");
                    }).show());
        }
        @JavascriptInterface public void upload(String where, String token, String page, String title, String desc) {
            if (locked()) return;
            if (video == null || token.isEmpty() || title.isEmpty()) {
                call("onStatus", "ভিডিও, টোকেন ও টাইটেল দিন");
                return;
            }
            runOnUiThread(() -> new android.app.AlertDialog.Builder(MainActivity.this)
                    .setTitle(where + "-এ আপলোড করব?").setMessage(title)
                    .setNegativeButton("বাতিল", null)
                    .setPositiveButton("হ্যাঁ", (d, w) -> background(() -> where.equals("youtube")
                            ? VideoTools.youtube(MainActivity.this, video, token, title, desc, "private")
                            : VideoTools.facebook(MainActivity.this, video, token, page, title, desc)))
                    .show());
        }
        @JavascriptInterface public void schedule(int hour, int minute, String text) {
            if (locked()) return;
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.set(java.util.Calendar.HOUR_OF_DAY, hour);
            c.set(java.util.Calendar.MINUTE, minute);
            c.set(java.util.Calendar.SECOND, 0);
            if (c.getTimeInMillis() <= System.currentTimeMillis()) c.add(java.util.Calendar.DATE, 1);
            Intent i = new Intent(MainActivity.this, ReminderReceiver.class).putExtra("text", text);
            android.app.PendingIntent p = android.app.PendingIntent.getBroadcast(MainActivity.this, hour * 60 + minute, i,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            getSystemService(android.app.AlarmManager.class).setInexactRepeating(
                    android.app.AlarmManager.RTC_WAKEUP, c.getTimeInMillis(), android.app.AlarmManager.INTERVAL_DAY, p);
        }
        @JavascriptInterface public void startListening() { voice("LISTEN", null); }
        @JavascriptInterface public void speak(String text) { voice("SPEAK", text); }
        @JavascriptInterface public void openAccessibilitySettings() {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
        @JavascriptInterface public void setHudState(String s) {
            call("onHudStateChanged", s);
            OverlayService os = OverlayService.getInstance();
            if (os != null) os.setState(s);
        }
        @JavascriptInterface public void toggleOverlay() {
            Intent i = new Intent(MainActivity.this, OverlayService.class);
            if (!Settings.canDrawOverlays(MainActivity.this)) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            } else if (locked()) return;
            else if (OverlayService.getInstance() != null) stopService(i);
            else startForegroundService(i);
        }
        @JavascriptInterface public boolean executeStep(String json) {
            if (locked()) return false;
            MayaAccessibilityService acc = MayaAccessibilityService.getInstance();
            if (acc == null) return false;
            try {
                JSONObject step = new JSONObject(json);
                // Every tap and every unknown action needs the user's approval.
                if (step.optString("action").equals("call")) {
                    String n = number(step.optString("text"));
                    if (n == null) { call("onStatus", "নম্বর পাওয়া যায়নি"); return false; }
                    step.put("number", n).put("text", step.optString("text") + " " + n);
                }
                if (!step.optString("action").matches("open_app|type|scroll|scroll_up|back|home|answer")) {
                    OverlayService os = OverlayService.getInstance();
                    if (os != null) os.showConfirmation(step);
                    return false;
                }
                runOnUiThread(() -> acc.execute(step));
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public void downloadModel(String url, double size, String sha) {
            if (locked()) return;
            Uri uri = Uri.parse(url);
            String name = uri.getLastPathSegment();
            if (!url.startsWith("https://huggingface.co/") || name == null || !name.endsWith(".gguf")) return;
            java.io.File dir = getExternalFilesDir("models");
            if (dir == null || dir.getUsableSpace() < size * 1.5) { notice("যথেষ্ট খালি জায়গা নেই।"); return; }
            if (new java.io.File(dir, name).exists()) { notice("ফাইলটি আগে থেকেই আছে বা নামছে।"); return; }
            runOnUiThread(() -> new android.app.AlertDialog.Builder(MainActivity.this)
                    .setTitle("Wi-Fi দিয়ে ডাউনলোড করব?").setMessage(name + " (" + Math.round(size / 1e6) + " MB)")
                    .setNegativeButton("বাতিল", null)
                    .setPositiveButton("হ্যাঁ", (d, w) -> {
                        getSystemService(android.app.DownloadManager.class).enqueue(new android.app.DownloadManager.Request(uri)
                                .setTitle(name).setAllowedOverMetered(false)
                                .setDestinationInExternalFilesDir(MainActivity.this, "models", name));
                        getSharedPreferences("maya", 0).edit().putString("sha_" + name, sha).apply();
                        call("onStatus", "ডাউনলোড সারিতে: " + name);
                    }).show());
        }
        @JavascriptInterface public String modelStatus() {
            StringBuilder out = new StringBuilder();
            try (android.database.Cursor c = getSystemService(android.app.DownloadManager.class).query(new android.app.DownloadManager.Query())) {
                while (c != null && c.moveToNext()) {
                    long done = c.getLong(c.getColumnIndexOrThrow("bytes_so_far")), total = c.getLong(c.getColumnIndexOrThrow("total_size"));
                    int s = c.getInt(c.getColumnIndexOrThrow("status"));
                    out.append(c.getString(c.getColumnIndexOrThrow("title"))).append(": ")
                       .append(s == 8 ? "সম্পন্ন" : s == 16 ? "ব্যর্থ" : s == 4 ? "থেমে আছে" : "চলছে")
                       .append(total > 0 ? " " + done * 100 / total + "%" : "").append('\n');
                }
            }
            return out.length() == 0 ? "কোনো ডাউনলোড নেই" : out.toString();
        }
        @JavascriptInterface public void verifyModels() {
            background(() -> {
                java.io.File[] files = getExternalFilesDir("models").listFiles();
                StringBuilder out = new StringBuilder("যাচাই:");
                for (java.io.File f : files == null ? new java.io.File[0] : files) {
                    java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                    try (java.io.InputStream in = new java.io.FileInputStream(f)) {
                        byte[] buf = new byte[1 << 16];
                        for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
                    }
                    boolean ok = String.format("%064x", new java.math.BigInteger(1, md.digest()))
                            .equals(getSharedPreferences("maya", 0).getString("sha_" + f.getName(), ""));
                    out.append('\n').append(f.getName()).append(ok ? " ✓" : " ✗ মেলেনি বা অসম্পূর্ণ");
                }
                return out.toString();
            });
        }
        @JavascriptInterface public String saveFile(String name, String content) {
            if (locked() || !name.matches("[A-Za-z0-9_-]+\\.html")) return "";
            try {
                byte[] data = content.getBytes("UTF-8");
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    android.content.ContentValues v = new android.content.ContentValues();
                    v.put("_display_name", name);
                    v.put("mime_type", "text/html");
                    Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) { out.write(data); }
                    return "সেভ হয়েছে: Download/" + name;
                }
                java.io.File file = new java.io.File(getExternalFilesDir(null), name);
                try (java.io.OutputStream out = new java.io.FileOutputStream(file)) { out.write(data); }
                return "সেভ হয়েছে: " + file.getPath();
            } catch (Exception e) { return ""; }
        }
        @JavascriptInterface public int confirmByVoice(boolean yes) {
            OverlayService os = OverlayService.getInstance();
            return os == null ? 0 : os.answer(yes);
        }
        @JavascriptInterface public String getMemory() {
            try (Scanner s = new Scanner(getAssets().open("memory.json"), "UTF-8")) {
                return s.useDelimiter("\\A").next();
            } catch (Exception e) { return "{\"learned\":{}}"; }
        }
    }
}
