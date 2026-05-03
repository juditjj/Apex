package com.example.apex;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import androidx.core.content.ContextCompat;
import android.view.View;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.BroadcastReceiver;
import android.os.Build;
import android.util.Log;
import java.util.UUID;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;


import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class ChatActivity extends AppCompatActivity implements MeshNetworkManager.MeshMessageListener {
    private static final String TAG = "ApexChat";
    private RecyclerView recyclerView;
    private ChatAdapter adapter;
    private EditText etMessage;
    private ImageButton btnSend, btnRecord;
    private TextView tvScanHint, tvMemberCount;
    private MeshAudioManager audioManager;

    private boolean isMeshReceiverRegistered = false;


    // Heartbeat & Refresh Handlers
    private final android.os.Handler heartbeatHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable heartbeatRunnable;
    private static final long REFRESH_INTERVAL_MS = 30000; // 30 seconds

    private PrefsManager prefsManager;
    private FirebaseFirestore db;
    private ListenerRegistration firestoreListener;
    private boolean isOnline;

    private List<BulletinMessage> chatList = new ArrayList<>();
    private static final int REQUEST_RECORD_AUDIO_PERMISSION = 200;

    // Mesh Network Manager instance
    private MeshNetworkManager meshManager;

    // Broadcast receiver for receiving messages from HomeHub (Nearby API)
    private final BroadcastReceiver meshChatReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if ("com.example.apex.MESH_CHAT_RECEIVED".equals(intent.getAction())) {
                String rawData = intent.getStringExtra("MESSAGE");
                parseAndDisplayMeshMessage(rawData);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        // 1. INITIALIZE UI ELEMENTS
        recyclerView = findViewById(R.id.rvChat);
        etMessage = findViewById(R.id.etMessage);
        btnSend = findViewById(R.id.btnSend);
        btnRecord = findViewById(R.id.btnRecord);
        tvScanHint = findViewById(R.id.tvScanHint);
        tvMemberCount = findViewById(R.id.tvMemberCount);

        // 2. INITIALIZE MANAGERS
        prefsManager = new PrefsManager(this);
        db = FirebaseFirestore.getInstance();
        isOnline = getIntent().getBooleanExtra("IS_ONLINE", false);
        meshManager = MeshNetworkManager.getInstance();
        audioManager = new MeshAudioManager();

        // 3. SET UP RECYCLERVIEW
        setupRecyclerView();

        // 4. USERNAME
        String username = prefsManager.getUsername();
        if (username == null || username.isEmpty()) {
            username = "Operative_" + Build.MODEL;
        }

        // 5. PERMISSIONS & MESH INIT
        if (!hasPermissions()) {
            requestPermissions();
        } else {
            setupMeshNetwork(username);
        }

        // 6. CONNECTIVITY LOGIC
        if (!isOnline) {
            registerMeshChatReceiver();
            startHeartbeatLoop();
            tvScanHint.setText("STATUS: MESH MODE - SCANNING...");
        } else {
            tvScanHint.setText("STATUS: UPLINK CONNECTED");
            listenToChat();
        }

        //  ONLINE UI RULE
        if (isOnline) {
            btnSend.setVisibility(View.VISIBLE);
            btnRecord.setVisibility(View.GONE);
        }

        // 7. INPUT LISTENERS (OFFLINE ONLY)
        etMessage.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {

                // 🔒 APPLY TO OFFLINE MODE ONLY
                if (!isOnline) {
                    if (s.toString().trim().length() > 0) {
                        btnSend.setVisibility(View.VISIBLE);
                        btnRecord.setVisibility(View.GONE);
                    } else {
                        btnSend.setVisibility(View.GONE);
                        btnRecord.setVisibility(View.VISIBLE);
                    }
                }
            }

            @Override public void afterTextChanged(Editable s) {}
        });

        btnSend.setOnClickListener(v -> postMessage());

        btnRecord.setOnTouchListener((v, event) -> {
            if (isOnline) return false; // safety guard

            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    if (ActivityCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO
                    ) != PackageManager.PERMISSION_GRANTED) {

                        ActivityCompat.requestPermissions(
                                this,
                                new String[]{Manifest.permission.RECORD_AUDIO},
                                REQUEST_RECORD_AUDIO_PERMISSION
                        );
                        return false;
                    }
                    startPublicRecording(v);
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setAlpha(1.0f);
                    File audioFile = audioManager.stopRecording();
                    if (audioFile != null && !isOnline) {
                        sendOfflineVoice(audioFile);
                    }
                    return true;
            }
            return false;
        });
    }


    private void registerMeshChatReceiver() {
        if (isMeshReceiverRegistered) return;

        IntentFilter filter = new IntentFilter("com.example.apex.MESH_CHAT_RECEIVED");

        ContextCompat.registerReceiver(
                this,
                meshChatReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
        );

        isMeshReceiverRegistered = true;
    }


    private void setupMeshNetwork(String username) {
        if (!meshManager.isInitialized()) {
            meshManager.init(getApplicationContext(), username);
        }
        meshManager.addListener(this);
        if (!isOnline) {
            meshManager.startMesh();
            updateMeshStatus();
        }
    }

    private void postMessage() {
        String content = etMessage.getText().toString().trim();
        if (content.isEmpty()) return;

        String username = prefsManager.getUsername();
        if (username == null) username = "Operative";

        // PRIVATE INVITE FORMAT
        if (content.startsWith("@")) {
            String[] parts = content.split(" ");

            if (parts.length == 2 && parts[1].matches("\\d{6}")) {

                String targetUsername = parts[0].substring(1);
                String roomCode = parts[1];
                long timestamp = System.currentTimeMillis();

                String privatePayload =
                        "PRIVATE_INVITE|" +
                                username + "|" +
                                targetUsername + "|" +
                                roomCode + "|" +
                                timestamp;

                // 🔵 ONLINE → Modified with User Validation & Visibility Tagging
                if (isOnline) {
                    String targetName = parts[0].substring(1);

                    // Create effectively final copies for the lambda expression
                    final String finalUsername = username;
                    final String finalContent = content;
                    final long finalTimestamp = timestamp;

                    db.collection("users").whereEqualTo("username", targetName).get()
                            .addOnCompleteListener(task -> {
                                if (task.isSuccessful() && task.getResult() != null && !task.getResult().isEmpty()) {
                                    // USER EXISTS: Proceed with sending private message
                                    BulletinMessage msg = new BulletinMessage(finalUsername, "> " + finalUsername + ": " + finalContent, finalTimestamp);
                                    msg.setType("PRIVATE"); // Tag for visibility filtering

                                    db.collection("squad_chat")
                                            .add(msg)
                                            .addOnSuccessListener(doc -> etMessage.setText(""));
                                } else {
                                    // USER DOES NOT EXIST: Toast error
                                    Toast.makeText(this, "Target user '" + targetName + "' does not exist.", Toast.LENGTH_SHORT).show();
                                }
                            });
                }
                // 🟣 OFFLINE → structured private invite
                else {
                    MeshPacket packet = new MeshPacket(
                            username,
                            username,
                            "PRIVATE",
                            "PUBLIC",
                            privatePayload,
                            timestamp,
                            UUID.randomUUID().toString(),
                            3
                    );

                    meshManager.sendBroadcastPacket(packet);

                    // Sender sees it
                    BulletinMessage msg = new BulletinMessage(
                            username,
                            "> " + username + ": " + content,
                            timestamp
                    );

                    addMessageToUI(msg);
                    etMessage.setText("");
                }
                return;
            } else {
                Toast.makeText(
                        this,
                        "Private code must be exactly 6 digits",
                        Toast.LENGTH_SHORT
                ).show();
                return;
            }
        }


        // ================= NORMAL CHAT (Untouched) =================
        BulletinMessage msg = new BulletinMessage(
                username,
                "> " + username + ": " + content,
                System.currentTimeMillis()
        );

        if (isOnline) {
            db.collection("squad_chat")
                    .add(msg)
                    .addOnSuccessListener(doc -> etMessage.setText(""));
        } else {
            addMessageToUI(msg);
            etMessage.setText("");

            MeshPacket packet = new MeshPacket(
                    username,
                    username,
                    "CHAT",
                    "PUBLIC",
                    content,
                    System.currentTimeMillis(),
                    UUID.randomUUID().toString(),
                    3
            );
            meshManager.sendBroadcastPacket(packet);
        }
    }

    private void parseAndDisplayMeshMessage(String rawData) {
        try {
            // rawData format: CHAT|Sender|Content|Time
            String[] parts = rawData.split("\\|");
            if (parts.length >= 4) {
                String sender = parts[1];   // Could be "SYSTEM" or Username
                String content = parts[2];  // The text (e.g., "> NETWORK ACTIVE...")
                long time = Long.parseLong(parts[3]);

                // Avoid duplicating my own messages that I just broadcasted
                if (sender.equals(prefsManager.getUsername())) return;

                String displayText;
                if ("SYSTEM".equals(sender)) {
                    displayText = content;
                } else {
                    displayText = "> " + sender + ": " + content;
                }

                BulletinMessage msg = new BulletinMessage(sender, displayText, time);
                addMessageToUI(msg);
            }
        } catch (Exception e) {
            Log.e(TAG, "Mesh Parse Error", e);
        }
    }


    @Override
    public void onMessageReceived(MeshPacket packet) {

        long publicChatClearedAt = prefsManager.getPublicChatClearedAt();
        if (packet.getTimestamp() <= publicChatClearedAt) return;

        String content = packet.getContent();
        if (content == null) return;

        // PRIVATE INVITE HANDLER
        if (content.startsWith("PRIVATE_INVITE|")) {

            String[] parts = content.split("\\|");
            if (parts.length < 5) return;

            String sender = parts[1];
            String target = parts[2];
            String roomCode = parts[3];

            String myUsername = prefsManager.getUsername();

            if (!sender.equalsIgnoreCase(myUsername)
                    && !target.equalsIgnoreCase(myUsername)) {
                return;
            }


            // ✅ Receiver sees invite
            BulletinMessage msg = new BulletinMessage(
                    sender,
                    "🔐 Private invite from @" + sender +
                            "\nTap to join room: " + roomCode,
                    packet.getTimestamp()
            );

            addMessageToUI(msg);
            return;
        }

        // ================= AUDIO =================
        if (content.startsWith("VOICE:")) {

            String base64Audio = content.substring(6);
            byte[] audioData = android.util.Base64.decode(
                    base64Audio,
                    android.util.Base64.NO_WRAP
            );

            String path = saveToSessionFile(audioData);

            BulletinMessage msg = new BulletinMessage(
                    packet.getSenderName(),
                    "AUDIO:THEM:" + path,
                    packet.getTimestamp()
            );

            addMessageToUI(msg);
            return;
        }

        // ================= TEXT =================
        if (!"CHAT".equals(packet.getType())) return;

        String displayText = "> " + packet.getSenderName() + ": " + content;
        BulletinMessage msg = new BulletinMessage(
                packet.getSenderName(),
                displayText,
                packet.getTimestamp()
        );

        addMessageToUI(msg);
    }




    private void sendOfflineVoice(File file) {
        try {
            byte[] fileBytes = new byte[(int) file.length()];

            try {
                FileInputStream fis = new FileInputStream(file);
                fis.read(fileBytes);
                fis.close();
            } catch (IOException e) {
                Log.e(TAG, "File read failed", e);
                return;
            }

            // Encode audio safely
            String base64Audio = android.util.Base64.encodeToString(
                    fileBytes,
                    android.util.Base64.NO_WRAP
            );

            String payload = "VOICE:" + base64Audio;

            MeshPacket packet = new MeshPacket(
                    prefsManager.getUsername(),
                    prefsManager.getUsername(),
                    "CHAT",
                    "PUBLIC",
                    payload,
                    System.currentTimeMillis(),
                    UUID.randomUUID().toString(),
                    3
            );

            meshManager.sendBroadcastPacket(packet);

            // Local echo
            String path = saveToSessionFile(fileBytes);
            BulletinMessage msg = new BulletinMessage(
                    prefsManager.getUsername(),
                    "AUDIO:ME:" + path,
                    System.currentTimeMillis()
            );

            addMessageToUI(msg);

        } catch (Exception e) {
            Log.e(TAG, "Offline voice send failed", e);
        }
    }

    private String saveToSessionFile(byte[] data) {
        try {
            String name = "audio_" + System.currentTimeMillis() + ".3gp";
            File file = new File(getExternalCacheDir(), name);

            try {
                FileOutputStream fos = new FileOutputStream(file);
                fos.write(data);
                fos.close();
            } catch (IOException e) {
                Log.e(TAG, "File write failed", e);
                return null;
            }


            return file.getAbsolutePath();
        } catch (Exception e) {
            Log.e(TAG, "Saving audio failed", e);
            return null;
        }
    }

    @Override
    public void onMeshStatusChanged(boolean isConnected, int peerCount) {
        runOnUiThread(() -> {
            // Define your custom color
            int myCustomColor = Color.parseColor("#B28DFF");

            if (tvMemberCount != null) {
                tvMemberCount.setText("MESH PEERS: " + peerCount);
                // Both states now use your custom purple shade
                tvMemberCount.setTextColor(myCustomColor);
            }

            if (tvScanHint != null) {
                tvScanHint.setText(isConnected ? "STATUS: MESH ACTIVE" : "STATUS: MESH SCANNING...");
                // Setting this to white or your custom color as well
                tvScanHint.setTextColor(myCustomColor);
            }
        });
    }

    private void updateMeshStatus() {
        if (!isOnline && meshManager != null) {
            int peerCount = meshManager.getConnectedPeerCount();
            tvMemberCount.setText("MESH PEERS: " + peerCount);

            // Applying your custom purple hex color
            tvMemberCount.setTextColor(Color.parseColor("#B28DFF"));
        }
    }

    private void setupRecyclerView() {
        adapter = new ChatAdapter();
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);
    }

    private void startPublicRecording(View v) {
        try {
            File tempFile = File.createTempFile("voice_" + System.currentTimeMillis(), ".3gp", getCacheDir());
            audioManager.startRecording(tempFile.getAbsolutePath());
            v.setAlpha(0.5f);
        } catch (IOException e) { e.printStackTrace(); }
    }



    private void listenToChat() {
        //Read purge time once
        long publicChatClearedAt = prefsManager.getPublicChatClearedAt();

        firestoreListener = db.collection("squad_chat")
                .orderBy("timestamp", Query.Direction.ASCENDING)
                .addSnapshotListener((snapshots, e) -> {
                    if (e != null || snapshots == null) return;

                    List<BulletinMessage> newMsgs = new ArrayList<>();

                    for (com.google.firebase.firestore.DocumentSnapshot doc : snapshots.getDocuments()) {
                        BulletinMessage msg = doc.toObject(BulletinMessage.class);
                        if (msg == null) continue;

                        //PURGE FILTER (DEVICE-ONLY)
                        if (msg.getTimestamp() <= publicChatClearedAt) {
                            continue; // ignore messages before purge
                        }

                        //Privacy Filtering
                        if ("PRIVATE".equals(msg.getType())) {
                            String myName = prefsManager.getUsername();
                            if (myName == null) myName = "";

                            boolean isSender = msg.getSender().equalsIgnoreCase(myName);
                            boolean isTarget = msg.getMessageContent().toLowerCase().contains("@" + myName.toLowerCase());

                            if (!isSender && !isTarget) continue; // Securely skip
                        }
                        newMsgs.add(msg);
                    }

                    chatList.clear();
                    chatList.addAll(newMsgs);
                    adapter.setMessages(chatList);
                    if (!chatList.isEmpty()) {
                        recyclerView.scrollToPosition(chatList.size() - 1);
                    }
                });
    }

    private void addMessageToUI(BulletinMessage msg) {
        runOnUiThread(() -> {
            chatList.add(msg);
            adapter.setMessages(chatList);
            recyclerView.scrollToPosition(chatList.size() - 1);
        });
    }

    private boolean hasPermissions() {
        String[] perms = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ?
                new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.NEARBY_WIFI_DEVICES,
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_ADVERTISE,
                        Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.RECORD_AUDIO
                }
                :
                new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.BLUETOOTH,
                        Manifest.permission.BLUETOOTH_ADMIN,
                        Manifest.permission.RECORD_AUDIO
                };

        for (String p : perms) {
            if (ContextCompat.checkSelfPermission(this, p)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }


    private void requestPermissions() {
        String[] perms = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ?
                new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.NEARBY_WIFI_DEVICES,
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_ADVERTISE,
                        Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.RECORD_AUDIO
                }
                :
                new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.BLUETOOTH,
                        Manifest.permission.BLUETOOTH_ADMIN,
                        Manifest.permission.RECORD_AUDIO
                };

        ActivityCompat.requestPermissions(this, perms, 1001);
    }


    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (firestoreListener != null) firestoreListener.remove();
        if (meshManager != null) meshManager.removeListener(this);

        if (isMeshReceiverRegistered) {
            try {
                unregisterReceiver(meshChatReceiver);
            } catch (Exception ignored) {}
            isMeshReceiverRegistered = false;
        }

        heartbeatHandler.removeCallbacksAndMessages(null);
    }


    @Override
    protected void onResume() {
        super.onResume();
        if (meshManager != null) {
            meshManager.addListener(this);
            int count = meshManager.getConnectedPeerCount();
            onMeshStatusChanged(count > 0, count);
        }
    }

    private void startHeartbeatLoop() {
        heartbeatRunnable = new Runnable() {
            @Override
            public void run() {
                updateMeshStatus();
                heartbeatHandler.postDelayed(this, REFRESH_INTERVAL_MS);
            }
        };
        heartbeatHandler.post(heartbeatRunnable);
    }
}