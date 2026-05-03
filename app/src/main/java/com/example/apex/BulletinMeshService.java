package com.example.apex;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BulletinMeshService extends Service implements MeshNetworkManager.MeshMessageListener {

    private static final String TAG = "BulletinMeshService";
    private MeshNetworkManager meshManager;

    // 🔥 ANR FIX: This background thread handles heavy disk work so the UI doesn't freeze
    private final ExecutorService diskExecutor = Executors.newSingleThreadExecutor();

    @Override
    public void onCreate() {
        super.onCreate();
        meshManager = MeshNetworkManager.getInstance();
        meshManager.addListener(this);
        Log.d(TAG, "Bulletin mesh service started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY; // survives activity switches
    }

    @Override
    public void onMessageReceived(MeshPacket packet) {
        diskExecutor.execute(() -> {
            // 1. Define the 1-hour lifespan (3600000 milliseconds)
            long MESSAGE_LIFESPAN = 3600000;

            if ("BULLETIN".equals(packet.getType())) {

                // 2. CHECK: Only process if the message is less than 1 hour old
                if ((System.currentTimeMillis() - packet.getTimestamp()) < MESSAGE_LIFESPAN) {

                    BulletinMessage msg = new BulletinMessage(
                            packet.getSenderName(),
                            packet.getContent(),
                            packet.getTimestamp()
                    );

                    // Save to disk (Your BulletinDiskCache already has the 1hr check inside)
                    BulletinDiskCache.save(getApplicationContext(), msg);

                    // Broadcast to the Activity to update the UI
                    Intent i = new Intent("com.example.apex.BULLETIN_RECEIVED");
                    i.putExtra("MESSAGE", "BULLETIN|" + msg.getUsername() + "|" + msg.getMessageContent() + "|" + msg.getTimestamp());
                    sendBroadcast(i);
                } else {
                    Log.d(TAG, "Ignored expired mesh message (> 1hr)");
                }
            }

            // ✅ Forward the packet to others only if it hasn't expired yet
            if (packet.getTtl() > 0 && (System.currentTimeMillis() - packet.getTimestamp()) < MESSAGE_LIFESPAN) {
                packet.setTtl(packet.getTtl() - 1);
                meshManager.sendBroadcastPacket(packet);
            }
        });
    }
    @Override
    public void onDestroy() {
        if (meshManager != null) {
            meshManager.removeListener(this);
        }
        diskExecutor.shutdown(); // Clean up thread
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // =====================================================
    // 🔒 DISK CACHE — NOW WITH GHOST PROTECTION
    // =====================================================
    public static class BulletinDiskCache {

        private static final String PREFS = "ApexBulletinPrefs";
        private static final String CACHE_KEY = "bulletin_messages_json";
        private static final long MESSAGE_LIFESPAN = 3600000; // 1 Hour.



        static synchronized void save(Context ctx, BulletinMessage msg) {
            if ((System.currentTimeMillis() - msg.getTimestamp()) > MESSAGE_LIFESPAN) {
                return; // Do not save expired messages
            }

            SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            List<BulletinMessage> list = load(ctx);

            // Prevent duplicates
            for (BulletinMessage m : list) {
                if (m.getTimestamp() == msg.getTimestamp() && m.getUsername().equals(msg.getUsername())) {
                    return;
                }
            }

            list.add(msg);
            prefs.edit().putString(CACHE_KEY, new Gson().toJson(list)).apply();
        }



        static List<BulletinMessage> load(Context ctx) {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String json = prefs.getString(CACHE_KEY, null);
            if (json == null) return new ArrayList<>();

            Type type = new TypeToken<ArrayList<BulletinMessage>>(){}.getType();
            List<BulletinMessage> list = new Gson().fromJson(json, type);
            if (list == null) return new ArrayList<>();

            boolean changed = false;
            long now = System.currentTimeMillis();
            for (int i = list.size() - 1; i >= 0; i--) {
                if (now - list.get(i).getTimestamp() > MESSAGE_LIFESPAN) {
                    list.remove(i);
                    changed = true;
                }
            }

            if (changed) {
                prefs.edit().putString(CACHE_KEY, new Gson().toJson(list)).apply();
            }

            return list;
        }
    }

    @Override
    public void onMeshStatusChanged(boolean isConnected, int peerCount) {}
}