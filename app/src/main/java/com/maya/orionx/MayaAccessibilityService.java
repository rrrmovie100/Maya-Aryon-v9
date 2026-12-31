package com.maya.orionx;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import org.json.JSONObject;

public class MayaAccessibilityService extends AccessibilityService {
    private static MayaAccessibilityService instance;
    static MayaAccessibilityService getInstance() { return instance; }

    private android.speech.tts.TextToSpeech tts;
    private int last = -1;

    private final android.content.BroadcastReceiver battery = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, Intent i) {
            if (!MainActivity.unlocked(c)) return;
            int level = c.getSystemService(android.os.BatteryManager.class)
                    .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
            String a = i.getAction();
            if (Intent.ACTION_POWER_CONNECTED.equals(a)) say("চার্জ হচ্ছে। এখন " + level + " শতাংশ চার্জ আছে।");
            else if (Intent.ACTION_POWER_DISCONNECTED.equals(a)) say("চার্জার ডিসকানেক্টেড। " + level + " শতাংশ চার্জ আছে।");
            else {
                if (last > 10 && level <= 10) say("চার্জ দশ পার্সেন্টে নেমে এসেছে।");
                else if (last > 20 && level <= 20) say("চার্জ বিশ পার্সেন্টে নেমে এসেছে।");
                last = level;
            }
        }
    };

    private void say(String text) { tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_ADD, null, "b"); }

    @Override
    protected void onServiceConnected() {
        instance = this;
        tts = new android.speech.tts.TextToSpeech(this, s -> {
            if (s == android.speech.tts.TextToSpeech.SUCCESS) tts.setLanguage(new java.util.Locale("bn", "BD"));
        });
        android.content.IntentFilter f = new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(battery, f);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
    @Override public void onDestroy() {
        instance = null;
        if (tts != null) { unregisterReceiver(battery); tts.shutdown(); }
        super.onDestroy();
    }

    void execute(JSONObject step) {
        String action = step.optString("action");
        String text = step.optString("text");
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (action.equals("call") && checkSelfPermission("android.permission.CALL_PHONE") == 0) {
            startActivity(new Intent(Intent.ACTION_CALL, android.net.Uri.fromParts("tel", step.optString("number"), null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (action.equals("answer") && checkSelfPermission("android.permission.ANSWER_PHONE_CALLS") == 0) {
            getSystemService(android.telecom.TelecomManager.class).acceptRingingCall();
        } else if (action.equals("open_app")) {
            Intent i = getPackageManager().getLaunchIntentForPackage(step.optString("package"));
            if (i == null) i = findByName(text);
            if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (action.equals("back")) performGlobalAction(GLOBAL_ACTION_BACK);
        else if (action.equals("home")) performGlobalAction(GLOBAL_ACTION_HOME);
        else if (action.equals("scroll")) scroll(root, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        else if (action.equals("scroll_up")) scroll(root, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        else if (action.equals("type") && root != null) {
            AccessibilityNodeInfo field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            if (field != null && !field.isPassword()) field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } else if (action.equals("click_text") && root != null && !text.isEmpty()) {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text)) {
                while (n != null && !n.isClickable()) n = n.getParent();
                if (n != null) { n.performAction(AccessibilityNodeInfo.ACTION_CLICK); break; }
            }
        }
    }

    private Intent findByName(String name) {
        if (name.isEmpty()) return null;
        android.content.pm.PackageManager pm = getPackageManager();
        Intent all = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(all, 0)) {
            if (r.loadLabel(pm).toString().toLowerCase().contains(name.toLowerCase().trim()))
                return pm.getLaunchIntentForPackage(r.activityInfo.packageName);
        }
        return null;
    }

    String readScreen() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || getPackageName().contentEquals(root.getPackageName())) return "";
        StringBuilder out = new StringBuilder("App: " + root.getPackageName() + "\n");
        collect(root, out);
        return out.toString();
    }

    private void collect(AccessibilityNodeInfo n, StringBuilder out) {
        if (n == null || n.isPassword() || out.length() > 3000) return;
        CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
        if (t != null && n.isVisibleToUser() && t.length() < 120) out.append(t).append('\n');
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out);
    }

    private boolean scroll(AccessibilityNodeInfo n, int direction) {
        if (n == null) return false;
        if (n.isScrollable()) return n.performAction(direction);
        for (int i = 0; i < n.getChildCount(); i++) if (scroll(n.getChild(i), direction)) return true;
        return false;
    }
}
