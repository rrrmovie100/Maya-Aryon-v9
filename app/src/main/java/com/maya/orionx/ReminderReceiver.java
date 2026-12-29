package com.maya.orionx;

import android.app.*;
import android.content.*;

public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        NotificationManager n = c.getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel("mission", "Mission", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        String text = i.getStringExtra("text");
        n.notify(text.hashCode(), new Notification.Builder(c, "mission").setContentTitle("Maya: আজকের মিশন")
                .setContentText(text).setContentIntent(open).setAutoCancel(true)
                .setSmallIcon(android.R.drawable.ic_popup_reminder).build());
    }
}
