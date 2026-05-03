package com.example.apex;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class BulletinActivity extends AppCompatActivity
        implements MeshNetworkManager.MeshMessageListener {

    private static final String TAG = "BulletinActivity";
    private static final String PREFS_NAME = "ApexBulletinPrefs";
    private static final String CACHE_KEY = "bulletin_messages_json";
    private static final String PENDING_DELETES_KEY = "pending_deletes_json";
    private static final long MESSAGE_LIFESPAN = 3600000; // 1 Hour.

    private RecyclerView recyclerView;
    private BulletinAdapter adapter;
    private EditText etMessage;
    private Button btnPost;

    private PrefsManager prefsManager;
    private FirebaseFirestore db;
    private ListenerRegistration firestoreListener;
    private MeshNetworkManager meshManager;

    private boolean isBulletinReceiverRegistered = false;

    private boolean isOnline;

    private final List<BulletinMessage> messageList = new ArrayList<>();

    private android.os.Handler cleanupHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable cleanupRunnable = new Runnable() {
        @Override
        public void run() {
            boolean changed = false;
            long now = System.currentTimeMillis();
            for (int i = messageList.size() - 1; i >= 0; i--) {
                if (now - messageList.get(i).getTimestamp() > MESSAGE_LIFESPAN) {
                    messageList.remove(i);
                    changed = true;
                }
            }
            if (changed) {
                saveMessagesToDisk();
            }
            if (adapter != null) {
                if (changed) {
                    adapter.setMessages(new ArrayList<>(messageList));
                } else {
                    adapter.notifyDataSetChanged();
                }
            }
            cleanupHandler.postDelayed(this, 60000);
        }
    };

    private final BroadcastReceiver bulletinMeshReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if ("com.example.apex.BULLETIN_RECEIVED".equals(intent.getAction())) {
                parseBulletinMeshMessage(intent.getStringExtra("MESSAGE"));
            }
        }
    };

    // --------------------------------------------------
    // LIFECYCLE
    // --------------------------------------------------
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_bulletin);

        if (ActivityCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {

            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                    1001
            );
        }

        prefsManager = new PrefsManager(this);
        db = FirebaseFirestore.getInstance();
        meshManager = MeshNetworkManager.getInstance();
        isOnline = getIntent().getBooleanExtra("IS_ONLINE", false);

        String username = prefsManager.getUsername();
        if (username == null || username.isEmpty()) {
            username = "Operative_" + (System.currentTimeMillis() % 1000);
        }

        if (!meshManager.isInitialized()) {
            meshManager.init(getApplicationContext(), username);
        }

        recyclerView = findViewById(R.id.recyclerViewBulletin);
        etMessage = findViewById(R.id.etMessage);
        btnPost = findViewById(R.id.btnPost);

        setupRecyclerView();
        loadMessagesFromDisk();

        startService(new Intent(this, BulletinMeshService.class));

        btnPost.setOnClickListener(v -> postMessage());

        if (isOnline) {
            listenToGlobalBulletin();
            syncOfflineMessagesToCloud();
        }
        else {
            // 🔥 REQUIRED FOR OFFLINE RECEIVE
            meshManager.addListener(this);
            registerBulletinBridge();
            requestMeshSync();
        }

        // Start background cleanup
        cleanupHandler.post(cleanupRunnable);
    }

    // --------------------------------------------------
    // POSTING
    // --------------------------------------------------
    private void postMessage() {
        String content = etMessage.getText().toString().trim();
        if (content.isEmpty()) return;

        String username = prefsManager.getUsername();
        long timestamp = System.currentTimeMillis();

        if (isOnline) {
            db.collection("global_bulletin")
                    .add(new BulletinMessage(username, content, timestamp))
                    .addOnSuccessListener(r -> etMessage.setText(""));
            return;
        }

        BulletinMessage msg = new BulletinMessage(username, content, timestamp);
        addLocalMessage(msg);
        etMessage.setText("");

        MeshPacket packet = new MeshPacket(
                username,
                username,
                "BULLETIN",
                "GLOBAL",
                content,
                timestamp,
                UUID.randomUUID().toString(),
                3
        );
        meshManager.sendBroadcastPacket(packet);
    }

    // --------------------------------------------------
    // MESH CALLBACK
    // --------------------------------------------------
    @Override
    public void onMessageReceived(final MeshPacket packet) {

        if ("BULLETIN".equals(packet.getType())) {
            if ((System.currentTimeMillis() - packet.getTimestamp()) > MESSAGE_LIFESPAN) {
                return; // Ignore expired
            }
            runOnUiThread(() -> addLocalMessage(
                    new BulletinMessage(packet.getSenderName(), packet.getContent(), packet.getTimestamp())
            ));
            if (packet.getTtl() > 0) {
                packet.setTtl(packet.getTtl() - 1);
                meshManager.sendBroadcastPacket(packet);
            }
            return;
        }



        if ("BULLETIN_SYNC_REQ".equals(packet.getType())) {
            if ((System.currentTimeMillis() - packet.getTimestamp()) > MESSAGE_LIFESPAN) {
                return;
            }
            for (BulletinMessage msg : messageList) {
                MeshPacket p = new MeshPacket(
                        msg.getUsername(),
                        msg.getUsername(),
                        "BULLETIN",
                        "GLOBAL",
                        msg.getMessageContent(),
                        msg.getTimestamp(),
                        UUID.randomUUID().toString(),
                        1
                );
                meshManager.sendBroadcastPacket(p);
            }
        }
    }

    // --------------------------------------------------
    // STORAGE
    // --------------------------------------------------
    private void addLocalMessage(BulletinMessage msg) {
        if ((System.currentTimeMillis() - msg.getTimestamp()) > MESSAGE_LIFESPAN) {
            return;
        }

        for (BulletinMessage m : messageList) {
            if (m.getTimestamp() == msg.getTimestamp()
                    && m.getMessageContent().equals(msg.getMessageContent())) {
                return;
            }
        }

        messageList.add(msg);
        saveMessagesToDisk();
        adapter.setMessages(new ArrayList<>(messageList));
        recyclerView.scrollToPosition(messageList.size() - 1);
    }

    private void saveMessagesToDisk() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        prefs.edit()
                .putString(CACHE_KEY, new Gson().toJson(messageList))
                .apply();
    }

    private void loadMessagesFromDisk() {
        messageList.clear();
        messageList.addAll(BulletinMeshService.BulletinDiskCache.load(this));
        adapter.setMessages(new ArrayList<>(messageList));
    }

    // --------------------------------------------------
    // CLOUD
    // --------------------------------------------------
    private void syncOfflineMessagesToCloud() {
        for (BulletinMessage msg : messageList) {
            if (msg.getDocumentId() == null && (System.currentTimeMillis() - msg.getTimestamp()) <= MESSAGE_LIFESPAN) {
                db.collection("global_bulletin").add(msg);
            }
        }
    }

    private void listenToGlobalBulletin() {
        firestoreListener = db.collection("global_bulletin")
                .orderBy("timestamp", Query.Direction.ASCENDING)
                .addSnapshotListener((snapshots, e) -> {
                    if (snapshots == null) return;

                    messageList.clear();
                    for (DocumentSnapshot d : snapshots.getDocuments()) {
                        BulletinMessage m = d.toObject(BulletinMessage.class);
                        if (m != null) {
                            Long ts = d.getLong("timestamp");
                            if (ts != null && (System.currentTimeMillis() - ts) <= MESSAGE_LIFESPAN) {
                                m.setDocumentId(d.getId());
                                messageList.add(m);
                            }
                        }
                    }
                    saveMessagesToDisk();
                    adapter.setMessages(new ArrayList<>(messageList));
                });
    }

    // --------------------------------------------------
    // HELPERS
    // --------------------------------------------------
    private void setupRecyclerView() {
        adapter = new BulletinAdapter();
        adapter.setCurrentUsername(prefsManager.getUsername());
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);
    }

    private void registerBulletinBridge() {
        if (isBulletinReceiverRegistered) return;
        IntentFilter filter = new IntentFilter("com.example.apex.BULLETIN_RECEIVED");
        // This handles both posts and deletes now
        ContextCompat.registerReceiver(this, bulletinMeshReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        isBulletinReceiverRegistered = true;
    }


    private void requestMeshSync() {
        MeshPacket syncReq = new MeshPacket(
                prefsManager.getUsername(),
                prefsManager.getUsername(),
                "BULLETIN_SYNC_REQ",
                "GLOBAL",
                "SYNC",
                System.currentTimeMillis(),
                UUID.randomUUID().toString(),
                3
        );
        meshManager.sendBroadcastPacket(syncReq);
    }

    private void parseBulletinMeshMessage(String raw) {
        if (raw == null) return;

        try {
            if (raw.startsWith("BULLETIN|")) {
                String[] p = raw.split("\\|", 4);
                if (p.length >= 4 && !p[1].equals(prefsManager.getUsername())) {
                    addLocalMessage(new BulletinMessage(p[1], p[2], Long.parseLong(p[3])));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Parse error", e);
        }
    }


    @Override
    public void onMeshStatusChanged(boolean isConnected, int peerCount) {
        // JADX version does NOTHING here
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadMessagesFromDisk();
        if (!isBulletinReceiverRegistered) {
            registerBulletinBridge();
        }
        if (!isOnline && meshManager != null) {
            // Remove first to prevent duplicate listener registration
            meshManager.removeListener(this);
            meshManager.addListener(this);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // DO NOT unregister here — keep receiver alive while app is running
        // It will be cleaned up in onDestroy only
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        cleanupHandler.removeCallbacks(cleanupRunnable);

        if (firestoreListener != null) firestoreListener.remove();

        if (meshManager != null) {
            meshManager.removeListener(this);
        }

        if (isBulletinReceiverRegistered) {
            try {
                unregisterReceiver(bulletinMeshReceiver);
            } catch (Exception ignored) {}
            isBulletinReceiverRegistered = false;
        }
    }

}