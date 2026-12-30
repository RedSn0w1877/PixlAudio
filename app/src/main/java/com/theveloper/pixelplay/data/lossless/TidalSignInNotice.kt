package com.theveloper.pixelplay.data.lossless

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.theveloper.pixelplay.MainActivityIntentContract
import com.theveloper.pixelplay.R

/**
 * Says that Tidal has ended the listener's sign-in, and leads to the page where a new one is made. Without it every song
 * quietly comes from elsewhere, and only somebody who opens the settings finds out.
 */
internal object TidalSignInNotice {
    private const val CHANNEL_ID = "tidal_sign_in"
    private const val NOTIFICATION_ID = 4211

    // By name: MainActivity::class would need an opt-in to Media3's UnstableApi.
    private const val MAIN_ACTIVITY_CLASS = "com.theveloper.pixelplay.MainActivity"

    @SuppressLint("MissingPermission") // Guarded by areNotificationsEnabled().
    fun show(context: Context) {
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.settings_tidal_section),
                NotificationManager.IMPORTANCE_LOW, // It comes while music plays: no sound.
            )
        )
        val openSettings = Intent()
            .setClassName(context.packageName, MAIN_ACTIVITY_CLASS)
            .setAction(MainActivityIntentContract.ACTION_OPEN_TIDAL)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(context.getString(R.string.settings_tidal_needs_sign_in_title))
            .setContentText(context.getString(R.string.settings_tidal_needs_sign_in_body))
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID,
                    openSettings,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .setAutoCancel(true)
            .build()
        notifications.notify(NOTIFICATION_ID, notification)
    }

    fun clear(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
}
