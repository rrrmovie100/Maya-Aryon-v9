package com.maya.orionx;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.net.*;
import org.json.JSONObject;

class VideoTools {
    static String youtube(Context c, Uri video, String token, String title, String desc, String privacy) throws Exception {
        JSONObject meta = new JSONObject()
                .put("snippet", new JSONObject().put("title", title).put("description", desc))
                .put("status", new JSONObject().put("privacyStatus", privacy));
        HttpURLConnection start = open("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status");
        start.setRequestProperty("Authorization", "Bearer " + token);
        start.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        try (OutputStream o = start.getOutputStream()) { o.write(meta.toString().getBytes("UTF-8")); }
        String session = start.getHeaderField("Location");
        if (session == null) throw new IOException("YouTube HTTP " + start.getResponseCode());
        HttpURLConnection put = open(session);
        put.setRequestMethod("PUT");
        put.setRequestProperty("Content-Type", "video/*");
        put.setChunkedStreamingMode(65536);
        try (OutputStream o = put.getOutputStream()) { copy(c, video, o); }
        return done(put, "YouTube");
    }

    static String facebook(Context c, Uri video, String token, String page, String title, String desc) throws Exception {
        String line = "--maya" + System.currentTimeMillis();
        HttpURLConnection h = open("https://graph-video.facebook.com/" + URLEncoder.encode(page, "UTF-8") + "/videos");
        h.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + line.substring(2));
        h.setChunkedStreamingMode(65536);
        try (OutputStream o = h.getOutputStream()) {
            String[][] fields = {{"access_token", token}, {"title", title}, {"description", desc}};
            for (String[] f : fields)
                o.write((line + "\r\nContent-Disposition: form-data; name=\"" + f[0] + "\"\r\n\r\n" + f[1] + "\r\n").getBytes("UTF-8"));
            o.write((line + "\r\nContent-Disposition: form-data; name=\"source\"; filename=\"v.mp4\"\r\nContent-Type: video/mp4\r\n\r\n").getBytes("UTF-8"));
            copy(c, video, o);
            o.write(("\r\n" + line + "--\r\n").getBytes("UTF-8"));
        }
        return done(h, "Facebook");
    }

    static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        return h;
    }

    private static void copy(Context c, Uri u, OutputStream o) throws IOException {
        try (InputStream in = c.getContentResolver().openInputStream(u)) {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        }
    }

    private static String done(HttpURLConnection h, String name) throws IOException {
        int code = h.getResponseCode();
        if (code >= 300) throw new IOException(name + " HTTP " + code);
        return name + " আপলোড হয়েছে।";
    }
}
