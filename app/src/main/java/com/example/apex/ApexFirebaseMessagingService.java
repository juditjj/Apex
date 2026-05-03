package com.example.apex;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

public class ApexFirebaseMessagingService extends FirebaseMessagingService {

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remoteMessage) {
        // Handle High-Priority SOS
        if (remoteMessage.getData().containsKey("high_priority_sos")) {
            String body = remoteMessage.getNotification() != null ? remoteMessage.getNotification().getBody() : "SOS Alert!";
            sendSOSNotification(body, remoteMessage.getData());
        } else if (remoteMessage.getNotification() != null) {
            sendRegularNotification(remoteMessage.getNotification().getBody());
        }
    }

    private void sendSOSNotification(String messageBody, java.util.Map<String, String> data) {
        Intent intent = new Intent(this, MapActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);

        // Pass Sender Data
        if (data != null) {
            if (data.containsKey("lat")) intent.putExtra("SOS_LAT", Double.parseDouble(data.get("lat")));
            if (data.containsKey("lng")) intent.putExtra("SOS_LNG", Double.parseDouble(data.get("lng")));
            if (data.containsKey("sender")) intent.putExtra("SOS_SENDER", data.get("sender"));
        }

        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        // SILENCE ACTION
        Intent stopIntent = new Intent(this, AlarmReceiver.class);
        stopIntent.setAction("STOP_ALARM");
        PendingIntent stopPendingIntent = PendingIntent.getBroadcast(this, 1, stopIntent,
                PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE);

        String channelId = "SOS_CHANNEL_ID";
        Uri alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (alarmSound == null) {
            alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        }

        NotificationCompat.Builder notificationBuilder =
                new NotificationCompat.Builder(this, channelId)
                        .setSmallIcon(R.mipmap.real)
                        .setContentTitle("HIGH PRIORITY SOS")
                        .setContentText(messageBody)
                        .setAutoCancel(true)
                        .setSound(alarmSound)
                        .setPriority(NotificationCompat.PRIORITY_MAX)
                        .setCategory(NotificationCompat.CATEGORY_ALARM)
                        .setFullScreenIntent(pendingIntent, true)
                        .setContentIntent(pendingIntent)
                        .addAction(android.R.drawable.ic_menu_close_clear_cancel, "SILENCE", stopPendingIntent);

        NotificationManager notificationManager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(channelId,
                    "SOS Alerts",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Channel for generic SOS alerts");
            channel.setSound(alarmSound, null);
            channel.enableVibration(true);
            notificationManager.createNotificationChannel(channel);
        }

        notificationManager.notify(999, notificationBuilder.build());
    }

    // Fallback for regular messages
    private void sendRegularNotification(String messageBody) {
        // Implementation for standard notifications (omitted for brevity unless requested)
    }

    @Override
    public void onNewToken(@NonNull String token) {
        // Update token on server if needed
    }
}