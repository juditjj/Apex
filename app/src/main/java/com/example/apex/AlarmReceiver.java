package com.example.apex;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Log.d("ApexSOS", "AlarmReceiver triggered with action: " + intent.getAction());

        if ("STOP_ALARM".equals(intent.getAction())) {
            // Method 1: Send broadcast to HomeHubActivity
            Intent silenceIntent = new Intent("com.example.apex.ACTION_SILENCE_ALARM");
            silenceIntent.setPackage(context.getPackageName());

            // Use both methods for reliability
            context.sendBroadcast(silenceIntent);

            // ALSO send via LocalBroadcastManager
            androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(context)
                    .sendBroadcast(silenceIntent);

            // Cancel both possible notification IDs
            android.app.NotificationManager nm = (android.app.NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(888); // HomeHubActivity's SOS notification
                nm.cancel(999); // Firebase SOS notification (from ApexFirebaseMessagingService)
            }

            Log.d("ApexSOS", "Silence broadcast sent and notifications cancelled");
        }
    }
}