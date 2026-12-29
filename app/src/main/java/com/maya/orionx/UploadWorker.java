package com.maya.orionx;

import android.app.*;
import android.content.Context;
import android.net.Uri;
import androidx.work.*;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.Scanner;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

public class UploadWorker extends Worker {
    public UploadWorker(Context c, WorkerParameters p) { super(c, p); }

    static void plan(Context c, long at, Uri video, String id, String secret, String refresh,
                     String title, String desc, String privacy) {
        // Secrets stay in app-private storage, not in the work database.
        c.getSharedPreferences("yt", 0).edit().putString("id", id).putString("secret", secret)
                .putString("refresh", refresh).apply();
        Data data = new Data.Builder().putString("video", video.toString()).putString("title", title)
                .putString("desc", desc).putString("privacy", privacy).build();
        WorkManager.getInstance(c).enqueue(new OneTimeWorkRequest.Builder(UploadWorker.class)
                .setInputData(data)
                .setInitialDelay(Math.max(0, at - System.currentTimeMillis()), TimeUnit.MILLISECONDS)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build());
    }

    @Override
    public Result doWork() {
        String message;
        try {
            android.content.SharedPreferences p = getApplicationContext().getSharedPreferences("yt", 0);
            String form = "grant_type=refresh_token";
            String[][] fields = {{"client_id", "id"}, {"client_secret", "secret"}, {"refresh_token", "refresh"}};
            for (String[] f : fields) form += "&" + f[0] + "=" + URLEncoder.encode(p.getString(f[1], ""), "UTF-8");
            HttpURLConnection h = VideoTools.open("https://oauth2.googleapis.com/token");
            try (OutputStream o = h.getOutputStream()) { o.write(form.getBytes("UTF-8")); }
            String token;
            try (Scanner s = new Scanner(h.getInputStream(), "UTF-8")) {
                token = new JSONObject(s.useDelimiter("\\A").next()).getString("access_token");
            }
            Data d = getInputData();
            message = VideoTools.youtube(getApplicationContext(), Uri.parse(d.getString("video")), token,
                    d.getString("title"), d.getString("desc"), d.getString("privacy"));
        } catch (Exception e) { message = "পোস্ট হয়নি: " + e.getMessage(); }
        NotificationManager n = getApplicationContext().getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel("upload", "Upload", NotificationManager.IMPORTANCE_DEFAULT));
        n.notify(30, new Notification.Builder(getApplicationContext(), "upload").setContentTitle("Maya")
                .setContentText(message).setSmallIcon(android.R.drawable.stat_sys_upload_done).build());
        // No automatic retry, so a video is never posted twice.
        return Result.success();
    }
}
