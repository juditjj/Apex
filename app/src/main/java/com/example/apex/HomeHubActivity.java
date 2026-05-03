package com.example.apex;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.app.NotificationManager;
import androidx.core.app.NotificationCompat;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.UUID;

public class HomeHubActivity extends AppCompatActivity implements MeshNetworkManager.MeshMessageListener {

    private static final String TAG = "ApexHub";
    private static final String SOS_CHANNEL_ID = "SOS_CHANNEL";
    private static final int SOS_NOTIFICATION_ID = 888; // Fixed ID for SOS

    private TextView tvStatus, tvWelcome;
    private PrefsManager prefsManager;

    private BroadcastReceiver silenceReceiver;
    private FirebaseFirestore db;
    private FusedLocationProviderClient fusedLocationClient;

    private boolean isOnline = false;
    private boolean isSosActive = false;
    private android.media.MediaPlayer mediaPlayer;

    // Track if we've already shown notification for current SOS session
    private String currentSosSessionId = null;
    private boolean hasShownSosNotification = false;

    // The ONLY manager we need
    private MeshNetworkManager meshManager;

    private static final String[] REQUIRED_PERMISSIONS;

    static {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            REQUIRED_PERMISSIONS = new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.NEARBY_WIFI_DEVICES,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.POST_NOTIFICATIONS
            };
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            REQUIRED_PERMISSIONS = new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT
            };
        } else {
            REQUIRED_PERMISSIONS = new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.BLUETOOTH,
                    Manifest.permission.BLUETOOTH_ADMIN,
                    Manifest.permission.ACCESS_WIFI_STATE,
                    Manifest.permission.CHANGE_WIFI_STATE
            };
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home_hub);

        // 1. INITIALIZE MANAGERS FIRST (So initializeUI can use them)
        prefsManager = new PrefsManager(this);
        db = FirebaseFirestore.getInstance();
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        meshManager = MeshNetworkManager.getInstance();

        // 2. INITIALIZE UI SECOND (Now prefsManager is ready!)
        initializeUI();

        // 3. SET UP MESH AND CALLBACKS THIRD
        String username = prefsManager.getUsername();
        if (username == null || username.isEmpty()) username = "Agent_" + Build.MODEL;

        if (!meshManager.isInitialized()) {
            meshManager.init(getApplicationContext(), username);
        }

        // Subscribe to updates
        meshManager.addListener(this);

        createNotificationChannel();
        setupNetworkCallback();

        // Register silence receiver
        androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(this)
                .registerReceiver(new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        if ("com.example.apex.ACTION_SILENCE_ALARM".equals(intent.getAction())) {
                            stopTacticalAlarm(); // This actually stops the sound
                            Log.d("ApexSOS", "Siren stopped by local bridge");

                            // Also dismiss the SOS notification
                            android.app.NotificationManager nm =
                                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                            if (nm != null) {
                                nm.cancel(SOS_NOTIFICATION_ID);
                            }
                        }
                    }
                }, new IntentFilter("com.example.apex.ACTION_SILENCE_ALARM"));

        if (!hasPermissions()) {
            requestPermissionsLauncher.launch(REQUIRED_PERMISSIONS);
        } else {
            meshManager.startMesh();
        }
    }

    private void setupNetworkCallback() {
        ConnectivityManager connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            connectivityManager.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull android.net.Network network) {
                    isOnline = true;
                    runOnUiThread(() -> {
                        updateMeshStatusDisplay(meshManager.getConnectedPeerCount());
                        Toast.makeText(HomeHubActivity.this, "UPLINK RESTORED", Toast.LENGTH_SHORT).show();
                    });
                }
                @Override
                public void onLost(@NonNull android.net.Network network) {
                    isOnline = false;
                    runOnUiThread(() -> {
                        updateMeshStatusDisplay(meshManager.getConnectedPeerCount());
                        Toast.makeText(HomeHubActivity.this, "UPLINK LOST: SWITCHING TO MESH", Toast.LENGTH_SHORT).show();
                    });
                }
            });
        }
    }

    private void initializeUI() {
        tvWelcome = findViewById(R.id.tvWelcome);
        tvStatus = findViewById(R.id.tvStatus);

        findViewById(R.id.btnNavMap).setOnClickListener(v -> openActivity(MapActivity.class));
        findViewById(R.id.btnNavChat).setOnClickListener(v -> openActivity(ChatActivity.class));
        findViewById(R.id.btnNavBulletin).setOnClickListener(v -> openActivity(BulletinActivity.class));
        findViewById(R.id.btnNavPrivate).setOnClickListener(v -> {
            String savedKey = prefsManager.getPrivateChatKey();
            Intent intent = new Intent(this, PrivateChatActivity.class);
            intent.putExtra("IS_ONLINE", isOnline);
            if (savedKey != null) intent.putExtra("JOIN_KEY", savedKey);
            startActivity(intent);
        });

        final Button btnSoS = findViewById(R.id.btnSoS);
        btnSoS.setOnClickListener(v -> toggleSOS(btnSoS));
        findViewById(R.id.navSettings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));

        String welcomeName = prefsManager.getUsername();
        tvWelcome.setText("Welcome, " + (welcomeName != null ? welcomeName : "Agent"));

        checkConnectivityState();
    }


    @Override
    public void onMeshStatusChanged(boolean isConnected, int peerCount) {
        runOnUiThread(() -> updateMeshStatusDisplay(peerCount));
    }

    @Override
    public void onMessageReceived(MeshPacket packet) {
        String type = packet.getType();
        String content = packet.getContent();
        String sender = packet.getSenderName();

        if ("SOS_UPDATE".equals(type)) {
            String[] parts = content.split("\\|");
            if (parts.length >= 3) {
                double lat = Double.parseDouble(parts[1]);
                double lng = Double.parseDouble(parts[2]);

                String sosSessionId = sender + "_" + (System.currentTimeMillis() / 10000);

                if (!sosSessionId.equals(currentSosSessionId)) {
                    currentSosSessionId = sosSessionId;
                    hasShownSosNotification = false;
                    playTacticalAlarm();
                }

                boolean firstTime = !hasShownSosNotification;

                if (firstTime) {
                    showSosNotification(sender, lat, lng);
                    broadcastSystemLog("> EMERGENCY SIGNAL DETECTED FROM: " + sender);
                    hasShownSosNotification = true;
                }

                broadcastSosToMap(sender, lat, lng);
            }
        }
        else if ("SOS_CANCEL".equals(type)) {
            // Reset SOS tracking
            currentSosSessionId = null;
            hasShownSosNotification = false;

            stopTacticalAlarm();
            broadcastSosCancelToMap(sender);

            // Cancel the notification
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(SOS_NOTIFICATION_ID);
        }
    }

    private void broadcastSosToMap(String sender, double lat, double lng) {
        Intent intent = new Intent("com.example.apex.SOS_UPDATE");
        intent.putExtra("SENDER", sender);
        intent.putExtra("LAT", lat);
        intent.putExtra("LNG", lng);
        sendBroadcast(intent);
    }

    private void showSosNotification(String sender, double lat, double lng) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, SOS_CHANNEL_ID)
                .setSmallIcon(R.mipmap.real)
                .setContentTitle("🚨 SOS ALERT")
                .setContentText("Emergency from " + sender)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setOngoing(true) // Makes notification persistent until cancelled
                .setAutoCancel(false); // Don't auto-cancel

        // Intent to open MapActivity
        Intent mapIntent = new Intent(this, MapActivity.class);
        mapIntent.putExtra("SOS_LAT", lat);
        mapIntent.putExtra("SOS_LNG", lng);
        mapIntent.putExtra("SOS_SENDER", sender);
        mapIntent.putExtra("IS_ONLINE", isOnline);
        mapIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);

        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, mapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        builder.setContentIntent(pendingIntent);

        // Silence action
        Intent silenceIntent = new Intent(this, AlarmReceiver.class);
        silenceIntent.setAction("STOP_ALARM");
        PendingIntent silencePending = PendingIntent.getBroadcast(this, 0, silenceIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        builder.addAction(android.R.drawable.ic_lock_silent_mode, "SILENCE", silencePending);

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.notify(SOS_NOTIFICATION_ID, builder.build());
    }

    private void broadcastSosCancelToMap(String sender) {
        Intent intent = new Intent("com.example.apex.SOS_CANCEL");
        intent.putExtra("SENDER", sender);
        sendBroadcast(intent);
    }

    private void updateMeshStatusDisplay(int peerCount) {
        runOnUiThread(() -> {
            // ADD THIS IF STATEMENT
            if (tvStatus == null) {
                Log.w(TAG, "tvStatus is null, skipping UI update");
                return;
            }

            String networkMode = isOnline ? "(ONLINE)" : "(OFFLINE)";
            tvStatus.setText("MESH: " + peerCount + " PEERS " + networkMode);

            if (peerCount > 0) {
                tvStatus.setTextColor(Color.WHITE);
            } else {
                tvStatus.setTextColor(Color.WHITE);
            }
        });
    }

    private void broadcastSystemLog(String text) {
        Intent intent = new Intent("com.example.apex.MESH_CHAT_RECEIVED");
        String formattedMsg = "CHAT|SYSTEM|" + text + "|" + System.currentTimeMillis();
        intent.putExtra("MESSAGE", formattedMsg);
        sendBroadcast(intent);
    }

    private java.util.concurrent.ScheduledExecutorService sosScheduler;

    private void toggleSOS(Button btn) {
        if (!isSosActive) {
            isSosActive = true;
            btn.setText("CANCEL SOS");
            currentSosSessionId = null; // Reset for new SOS session
            hasShownSosNotification = false;
            startSOSLoop();
        } else {
            stopSOS(btn);
        }
    }

    private void startSOSLoop() {
        sosScheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();

        sosScheduler.scheduleAtFixedRate(() -> {
            if (isSosActive && ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {

                // Use a separate thread for location and network operations
                new Thread(() -> {
                    try {
                        com.google.android.gms.tasks.CancellationTokenSource cts = new com.google.android.gms.tasks.CancellationTokenSource();

                        fusedLocationClient.getCurrentLocation(
                                com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY, // Lower accuracy for battery
                                cts.getToken()
                        ).addOnSuccessListener(location -> {
                            if (location != null) {
                                String user = prefsManager.getUsername();
                                String content = "SOS_UPDATE|" + location.getLatitude() + "|" + location.getLongitude();

                                MeshPacket packet = new MeshPacket(
                                        user, user, "SOS_UPDATE", "PUBLIC", content,
                                        System.currentTimeMillis(), UUID.randomUUID().toString(), 3
                                );

                                // Send from background thread
                                meshManager.sendBroadcastPacket(packet);
                            }
                        });
                    } catch (Exception e) {
                        Log.e("ApexSOS", "SOS Loop Error: " + e.getMessage());
                    }
                }).start();
            }
        }, 0, 30, java.util.concurrent.TimeUnit.SECONDS); // Increase to 30 seconds
    }

    private void stopSOS(Button btn) {
        isSosActive = false;
        btn.setText("SOS BROADCAST");

        if (sosScheduler != null && !sosScheduler.isShutdown()) {
            sosScheduler.shutdownNow();
        }

        // Broadcast Cancel
        MeshPacket packet = new MeshPacket(prefsManager.getUsername(), prefsManager.getUsername(), "SOS_CANCEL", "PUBLIC", "SOS_CANCEL", System.currentTimeMillis(), UUID.randomUUID().toString(), 3);
        meshManager.sendBroadcastPacket(packet);

        stopTacticalAlarm();

        // Clear tracking
        currentSosSessionId = null;
        hasShownSosNotification = false;
    }

    private void checkConnectivityState() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm != null) {
            NetworkCapabilities capabilities = cm.getNetworkCapabilities(cm.getActiveNetwork());
            isOnline = capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        }
        updateMeshStatusDisplay(meshManager.getConnectedPeerCount());
    }

    private boolean hasPermissions() {
        for (String perm : REQUIRED_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private final ActivityResultLauncher<String[]> requestPermissionsLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> meshManager.startMesh());

    private void openActivity(Class<?> cls) {
        Intent intent = new Intent(this, cls);
        intent.putExtra("IS_ONLINE", isOnline);
        startActivity(intent);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.NotificationChannel channel = new android.app.NotificationChannel(
                    SOS_CHANNEL_ID, "Tactical Alerts", android.app.NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Channel for SOS alerts");
            channel.enableVibration(true);
            channel.setLockscreenVisibility(android.app.Notification.VISIBILITY_PUBLIC);
            getSystemService(android.app.NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private void playTacticalAlarm() {
        if (mediaPlayer == null) {
            try {
                mediaPlayer = new android.media.MediaPlayer();
                mediaPlayer.setDataSource(this, android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM));
                mediaPlayer.setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build());
                mediaPlayer.setLooping(true);
                mediaPlayer.prepare();
                mediaPlayer.start();
            } catch (Exception e) { e.printStackTrace(); }
        }
    }

    private void stopTacticalAlarm() {
        if (mediaPlayer != null) {
            mediaPlayer.stop();
            mediaPlayer.release();
            mediaPlayer = null;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateMeshStatusDisplay(meshManager.getConnectedPeerCount());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        meshManager.removeListener(this);
        stopTacticalAlarm();

        // Cancel any ongoing SOS
        if (sosScheduler != null && !sosScheduler.isShutdown()) {
            sosScheduler.shutdownNow();
        }
    }
}