package com.marodriguezd.auratranscribe;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import androidx.core.app.NotificationCompat;

/** Foreground-service notification plumbing shared by the overlay and the subtitles. */
public final class Notifications {

    private Notifications() { }

    public static void ensureChannel(Context ctx, String id, int nameRes, int descriptionRes) {
        NotificationChannel channel = new NotificationChannel(id, ctx.getString(nameRes),
                NotificationManager.IMPORTANCE_LOW);
        if (descriptionRes != 0) channel.setDescription(ctx.getString(descriptionRes));
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) nm.createNotificationChannel(channel);
    }

    public static PendingIntent serviceIntent(Context ctx, Class<?> service, String action,
            int requestCode) {
        Intent intent = new Intent(ctx, service).setAction(action);
        return PendingIntent.getService(ctx, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static NotificationCompat.Builder ongoing(Context ctx, String channelId, int titleRes,
            int bodyRes, int iconRes, PendingIntent contentIntent) {
        return new NotificationCompat.Builder(ctx, channelId)
                .setContentTitle(ctx.getString(titleRes))
                .setContentText(ctx.getString(bodyRes))
                .setSmallIcon(iconRes)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setContentIntent(contentIntent);
    }

    public static void post(Context ctx, int id, String channelId, CharSequence title,
            CharSequence body, int iconRes, PendingIntent contentIntent) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, channelId)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setSmallIcon(iconRes)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(contentIntent)
                .setAutoCancel(true);
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(id, builder.build());
    }
}
