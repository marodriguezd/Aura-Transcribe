package com.marodriguezd.auratranscribe

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Foreground-service notification plumbing shared by the overlay and the subtitles. */
object Notifications {

    @JvmStatic
    fun ensureChannel(ctx: Context, id: String, nameRes: Int, descriptionRes: Int) {
        val channel = NotificationChannel(
            id, ctx.getString(nameRes),
            NotificationManager.IMPORTANCE_LOW
        )
        if (descriptionRes != 0) channel.description = ctx.getString(descriptionRes)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm != null) nm.createNotificationChannel(channel)
    }

    @JvmStatic
    fun serviceIntent(
        ctx: Context, service: Class<*>, action: String?,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(ctx, service).setAction(action)
        return PendingIntent.getService(
            ctx, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @JvmStatic
    fun ongoing(
        ctx: Context, channelId: String, titleRes: Int,
        bodyRes: Int, iconRes: Int, contentIntent: PendingIntent?
    ): NotificationCompat.Builder {
        return NotificationCompat.Builder(ctx, channelId)
            .setContentTitle(ctx.getString(titleRes))
            .setContentText(ctx.getString(bodyRes))
            .setSmallIcon(iconRes)
            // The ongoing service notifications wear the
            // affirmative action colour (§3.20).
            .setColor(ContextCompat.getColor(ctx, R.color.aura_action_affirmative))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(contentIntent)
    }

    @JvmStatic
    fun post(
        ctx: Context, id: Int, channelId: String, title: CharSequence?,
        body: CharSequence?, iconRes: Int, contentIntent: PendingIntent?
    ) {
        val builder = NotificationCompat.Builder(ctx, channelId)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSmallIcon(iconRes)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm != null) nm.notify(id, builder.build())
    }
}
