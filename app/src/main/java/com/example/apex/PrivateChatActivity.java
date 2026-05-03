package com.example.apex;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.view.MotionEvent;
import androidx.core.app.ActivityCompat;
import java.io.File;
import java.io.FileInputStream;
import android.media.MediaPlayer;
import android.view.ViewGroup;
import android.graphics.Color;
import android.widget.TextView;
import android.widget.Toast;
import java.io.FileOutputStream;
import java.util.UUID;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.util.Log;
import android.widget.ViewFlipper;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class PrivateChatActivity extends AppCompatActivity implements MeshNetworkManager.MeshMessageListener {

    private static final String TAG = "PrivateChat";
    private ViewFlipper viewFlipper;
    private ListenerRegistration roomStateListener;
    private EditText etSecureKey, etPrivateMessage;
    private boolean isOfflineRoomOwner = false;
    private TextView tvChatTitle, tvAuthLabel, tvGeneratedKeyDisplay, tvMeshStatus;
    private ListView rvChat;
    private ArrayAdapter<String> adapter;

    private static final int REQUEST_RECORD_AUDIO_PERMISSION = 200;
    private MeshAudioManager audioManager;
    private List<String> terminalLines = new ArrayList<>();
    private ImageButton btnDeleteRoom, btnSend, btnRecord;

    private FirebaseFirestore db;
    private PrefsManager prefsManager;
    private ListenerRegistration messageListener;

    private String currentChannelKey = "";
    private String currentMode = "";
    private boolean isCreator = false;
    private boolean isOnline = false;
    private MeshNetworkManager meshManager;

    private final HashMap<String, Long> roomPresenceMap = new HashMap<>();
    private final android.os.Handler presenceHandler = new android.os.Handler();
    private Runnable presenceRunnable;

    private void startPresencePulse() {
        if (presenceRunnable != null) return;
        presenceRunnable = new Runnable() {
            @Override
            public void run() {
                // 1. Broadcast presence to others in the room
                MeshPacket pulse = new MeshPacket(prefsManager.getUsername(), prefsManager.getUsername(),
                        "PRESENCE", currentChannelKey, "ACTIVE", System.currentTimeMillis(), UUID.randomUUID().toString(), 1);
                meshManager.sendBroadcastPacket(pulse);

                // 2. Remove stale peers (older than 12s)
                long now = System.currentTimeMillis();
                roomPresenceMap.entrySet().removeIf(entry -> (now - entry.getValue() > 12000));

                // 3. Update UI (Only if offline)
                if (!isOnline) {
                    updateMeshStatus(roomPresenceMap.size());
                }
                presenceHandler.postDelayed(this, 5000);
            }
        };
        presenceHandler.post(presenceRunnable);
    }

    private final BroadcastReceiver privateMeshReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if ("com.example.apex.PRIVATE_CHAT_RECEIVED".equals(intent.getAction())) {
                String rawData = intent.getStringExtra("MESSAGE");
                parsePrivateMeshMessage(rawData);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_private_chat);

        db = FirebaseFirestore.getInstance();
        prefsManager = new PrefsManager(this);
        meshManager = MeshNetworkManager.getInstance();

        String username = prefsManager.getUsername();
        if (username == null || username.isEmpty()) {
            username = "Operative_" + System.currentTimeMillis() % 1000;
        }

        if (!meshManager.isInitialized()) {
            meshManager.init(getApplicationContext(), username);
        }
        meshManager.addListener(this);

        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        android.net.NetworkCapabilities capabilities = cm.getNetworkCapabilities(cm.getActiveNetwork());
        isOnline = capabilities != null && capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);

        initUI();
        audioManager = new MeshAudioManager();
        validatePrivateRoom();

        String savedKey = getIntent().getStringExtra("JOIN_KEY");
        if (savedKey != null) {
            currentChannelKey = savedKey;
            isCreator = prefsManager.isPrivateChatCreator();
            if (!isOnline) {
                enterChat();
                meshManager.addListener(this);
            } else {
                checkRoomExists(savedKey);
            }
        }

        if (!isOnline && meshManager.isInitialized()) {
            meshManager.startMesh();
            registerPrivateBridge();
        }
    }

    private void validatePrivateRoom() {
        String currentKey = prefsManager.getPrivateChatKey();
        if (currentKey == null || currentKey.isEmpty() || !isOnline) return;

        db.collection("private_chats").document(currentKey)
                .get()
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful() && task.getResult() != null) {
                        if (!task.getResult().exists()) {
                            handleRoomEviction();
                        }
                    }
                });
    }

    private void listenForRoomDeletionOnline() {
        if (!isOnline) return;
        if (roomStateListener != null) {
            roomStateListener.remove();
            roomStateListener = null;
        }
        roomStateListener = db.collection("private_chats")
                .document(currentChannelKey)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) return;
                    if (snapshot == null || !snapshot.exists()) {
                        handleRoomEviction();
                    }
                });
    }

    private void handleRoomEviction() {
        if (meshManager != null) meshManager.removeListener(this);
        prefsManager.savePrivateChatSession(null, false);
        runOnUiThread(() -> {
            Toast.makeText(PrivateChatActivity.this, "🔐 Private room closed by creator", Toast.LENGTH_LONG).show();
            Intent intent = new Intent(PrivateChatActivity.this, HomeHubActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
    }

    private void registerPrivateBridge() {
        IntentFilter filter = new IntentFilter("com.example.apex.PRIVATE_CHAT_RECEIVED");
        androidx.core.content.ContextCompat.registerReceiver(this, privateMeshReceiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    private void initUI() {
        viewFlipper = findViewById(R.id.viewFlipper);
        etSecureKey = findViewById(R.id.etSecureKey);
        tvAuthLabel = findViewById(R.id.tvAuthLabel);
        tvGeneratedKeyDisplay = findViewById(R.id.tvGeneratedKeyDisplay);

        findViewById(R.id.btnModeCreate).setOnClickListener(v -> {
            currentMode = "CREATE";
            isCreator = true;
            String key = String.format("%06d", new Random().nextInt(999999));
            etSecureKey.setText(key);
            tvGeneratedKeyDisplay.setText(key);
            setupAuthUI("SECURE KEY GENERATED", View.GONE, View.VISIBLE);
        });

        findViewById(R.id.btnModeJoin).setOnClickListener(v -> {
            currentMode = "JOIN";
            isCreator = false;
            setupAuthUI("ENTER UPLINK PIN", View.VISIBLE, View.GONE);
        });

        findViewById(R.id.btnSubmitKey).setOnClickListener(v -> {
            currentChannelKey = etSecureKey.getText().toString().trim();
            if (currentChannelKey.length() == 6) {
                if ("CREATE".equals(currentMode)) createFirestoreChannel();
                else checkRoomExists(currentChannelKey);
            } else {
                Toast.makeText(this, "Key must be 6 digits", Toast.LENGTH_SHORT).show();
            }
        });

        findViewById(R.id.btnBackToMode).setOnClickListener(v -> viewFlipper.setDisplayedChild(0));
    }

    private void setupAuthUI(String label, int editVis, int displayVis) {
        tvAuthLabel.setText(label);
        etSecureKey.setVisibility(editVis);
        tvGeneratedKeyDisplay.setVisibility(displayVis);
        viewFlipper.setDisplayedChild(1);
    }
    private void checkRoomExists(String key) {
        final String sanitizedKey = key.trim();
        currentChannelKey = sanitizedKey;

        if (isOnline) {
            db.collection("private_chats").document(sanitizedKey)
                    .get()
                    .addOnCompleteListener(task -> {
                        if (task.isSuccessful() && task.getResult() != null && task.getResult().exists()) {
                            enterChat();
                        } else {
                            Toast.makeText(this, "Room not found", Toast.LENGTH_SHORT).show();
                        }
                    });
        } else {
            enterChat();
            meshManager.addListener(this);
        }
    }

    private void createFirestoreChannel() {
        if (isOnline) {
            final String sanitizedKey = etSecureKey.getText().toString().trim();
            currentChannelKey = sanitizedKey;
            Map<String, Object> data = new HashMap<>();
            data.put("creatorId", prefsManager.getUsername());
            data.put("createdAt", System.currentTimeMillis());

            db.collection("private_chats")
                    .document(sanitizedKey)
                    .set(data)
                    .addOnSuccessListener(aVoid -> enterChat())
                    .addOnFailureListener(e -> Toast.makeText(this, "Creation failed", Toast.LENGTH_SHORT).show());
        } else {
            enterChat();
            meshManager.addListener(this);
        }
    }

    private void enterChat() {
        prefsManager.savePrivateChatSession(currentChannelKey, isCreator);
        viewFlipper.setDisplayedChild(2);

        rvChat = findViewById(R.id.rvChat);
        etPrivateMessage = findViewById(R.id.etMessage);
        tvChatTitle = findViewById(R.id.tvChatTitle);
        btnDeleteRoom = findViewById(R.id.btnDeleteRoom);
        tvMeshStatus = findViewById(R.id.tvMeshStatus);
        btnSend = findViewById(R.id.btnSend);
        btnRecord = findViewById(R.id.btnRecord);

        tvChatTitle.setText("PRIVATE CHAT: " + currentChannelKey);

        adapter = new ArrayAdapter<String>(this, R.layout.item_chat_terminal, R.id.tvTerminalText, terminalLines) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View view = super.getView(position, convertView, parent);
                TextView tv = view.findViewById(R.id.tvTerminalText);
                String msg = getItem(position);
                if (msg == null) return view;
                if (msg.startsWith("AUDIO:")) {
                    String[] parts = msg.split(":", 3);
                    if (parts.length < 3) return view;
                    String path = parts[2];
                    tv.setText("▶ 🎤 Voice Message (Tap to Play)");
                    tv.setTextColor(Color.parseColor("#B28DFF"));
                    view.setOnClickListener(v -> {
                        try {
                            MediaPlayer mp = new MediaPlayer();
                            mp.setDataSource(path);
                            mp.setOnPreparedListener(MediaPlayer::start);
                            mp.prepareAsync();
                        } catch (Exception e) {
                            Toast.makeText(PrivateChatActivity.this, "Audio playback failed", Toast.LENGTH_SHORT).show();
                        }
                    });
                } else {
                    tv.setText(msg);
                    tv.setTextColor(Color.parseColor("#B28DFF"));
                    view.setOnClickListener(null);
                }
                return view;
            }
        };
        rvChat.setAdapter(adapter);

        if (isOnline) {
            btnSend.setVisibility(View.VISIBLE);
            btnRecord.setVisibility(View.GONE);
            listenForMessages();
            listenForRoomDeletionOnline();
        } else {
            btnSend.setVisibility(View.GONE);
            btnRecord.setVisibility(View.VISIBLE);
        }

        etPrivateMessage.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!isOnline) {
                    boolean hasText = s.toString().trim().length() > 0;
                    btnSend.setVisibility(hasText ? View.VISIBLE : View.GONE);
                    btnRecord.setVisibility(hasText ? View.GONE : View.VISIBLE);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        btnSend.setOnClickListener(v -> sendMessage());
        btnRecord.setOnTouchListener((v, event) -> {
            if (isOnline) return false;
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RECORD_AUDIO_PERMISSION);
                        return false;
                    }
                    try {
                        File tempFile = File.createTempFile("priv_voice_" + System.currentTimeMillis(), ".3gp", getCacheDir());
                        audioManager.startRecording(tempFile.getAbsolutePath());
                        v.setAlpha(0.5f);
                    } catch (Exception e) { Log.e(TAG, "Recording failed", e); }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setAlpha(1.0f);
                    File audioFile = audioManager.stopRecording();
                    if (audioFile != null) sendOfflinePrivateVoice(audioFile);
                    return true;
            }
            return false;
        });

        btnDeleteRoom.setVisibility(View.VISIBLE);
        btnDeleteRoom.setOnClickListener(v -> {
            if (isCreator) terminateRoom();
            else exitRoom();
        });

        updateMeshStatus(meshManager.getConnectedPeerCount());
        startPresencePulse();
        addTerminalLine("SYSTEM", "🔐 Encryption Active on Room: " + currentChannelKey);
    }

    private String saveToSessionFile(byte[] data) {
        try {
            String name = "audio_" + System.currentTimeMillis() + ".3gp";
            File file = new File(getExternalCacheDir(), name);
            FileOutputStream fos = new FileOutputStream(file);
            fos.write(data);
            fos.close();
            return file.getAbsolutePath();
        } catch (Exception e) { return null; }
    }

    private void exitRoom() {
        prefsManager.savePrivateChatSession(null, false);
        finish();
    }

    private void addTerminalLine(String sender, String content) {
        terminalLines.add("> " + sender + ": " + content);
        adapter.notifyDataSetChanged();
        rvChat.setSelection(adapter.getCount() - 1);
    }

    private void listenForMessages() {
        messageListener = db.collection("private_chats")
                .document(currentChannelKey)
                .collection("messages")
                .orderBy("timestamp", Query.Direction.ASCENDING)
                .addSnapshotListener((snapshots, e) -> {
                    if (e != null || snapshots == null) return;
                    terminalLines.clear();
                    for (DocumentSnapshot doc : snapshots.getDocuments()) {
                        terminalLines.add("> " + doc.getString("sender") + ": " + doc.getString("messageContent"));
                    }
                    adapter.notifyDataSetChanged();
                    rvChat.setSelection(adapter.getCount() - 1);
                });
    }

    private void sendMessage() {
        String content = etPrivateMessage.getText().toString().trim();
        if (content.isEmpty()) return;
        String username = prefsManager.getUsername();
        if (isOnline) {
            Map<String, Object> msg = new HashMap<>();
            msg.put("sender", username);
            msg.put("messageContent", content);
            msg.put("timestamp", System.currentTimeMillis());
            db.collection("private_chats").document(currentChannelKey).collection("messages").add(msg);
            etPrivateMessage.setText("");
        } else {
            addTerminalLine(username, content);
            etPrivateMessage.setText("");
            MeshPacket packet = new MeshPacket(username, username, "PRIVATE", currentChannelKey, content, System.currentTimeMillis(), UUID.randomUUID().toString(), 3);
            meshManager.sendBroadcastPacket(packet);
        }
    }

    private void parsePrivateMeshMessage(String rawData) {
        try {
            String[] parts = rawData.split("\\|");
            if (parts.length >= 5 && parts[1].equals(currentChannelKey) && "TERMINATE_SIGNAL".equals(parts[3])) {
                handleRoomEviction();
            }
        } catch (Exception e) { Log.e(TAG, "Parse Error", e); }
    }

    private void terminateRoom() {
        String username = prefsManager.getUsername();
        MeshPacket killPacket = new MeshPacket(username, username, "ROOM_DELETE", currentChannelKey, "TERMINATE_SIGNAL", System.currentTimeMillis(), UUID.randomUUID().toString(), 3);
        meshManager.sendBroadcastPacket(killPacket);
        if (isOnline) {
            db.collection("private_chats").document(currentChannelKey).delete().addOnSuccessListener(aVoid -> handleRoomEviction());
        } else {
            handleRoomEviction();
        }
    }

    @Override
    public void onMessageReceived(MeshPacket packet) {
        if (!currentChannelKey.equals(packet.getChannelKey())) return;
        String content = packet.getContent();
        if (content == null) return;
        if ("PRESENCE".equals(packet.getType())) {
            roomPresenceMap.put(packet.getSenderName(), System.currentTimeMillis());
            return;
        }
        if (content.startsWith("VOICE:")) {
            if (packet.getSenderName().equals(prefsManager.getUsername())) return;
            String base64Audio = content.substring(6);
            new Thread(() -> {
                byte[] audioData = android.util.Base64.decode(base64Audio, android.util.Base64.NO_WRAP);
                String path = saveToSessionFile(audioData);
                runOnUiThread(() -> {
                    terminalLines.add("AUDIO:THEM:" + path);
                    adapter.notifyDataSetChanged();
                    rvChat.setSelection(adapter.getCount() - 1);
                });
            }).start();
            return;
        }
        if ("PRIVATE".equals(packet.getType()) && !packet.getSenderName().equals(prefsManager.getUsername())) {
            runOnUiThread(() -> addTerminalLine(packet.getSenderName(), content));
        }
        if ("ROOM_DELETE".equals(packet.getType())) handleRoomEviction();
    }

    @Override
    public void onMeshStatusChanged(boolean isConnected, int peerCount) {
        runOnUiThread(() -> updateMeshStatus(peerCount));
    }

    private void updateMeshStatus(int meshAntennaCount) {
        runOnUiThread(() -> {
            if (tvMeshStatus == null) return;
            int purple = Color.parseColor("#B28DFF");
            if (isOnline) {
                tvMeshStatus.setText("🔗 CLOUD LINK ACTIVE");
            } else {
                int roomPeers = roomPresenceMap.size();
                if (roomPeers > 0) tvMeshStatus.setText("✅ MESH ACTIVE: " + roomPeers + " PEER(S)");
                else tvMeshStatus.setText("⚠️ MESH SCANNING...");
            }
            tvMeshStatus.setTextColor(purple);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        validatePrivateRoom();
        if (meshManager != null) {
            meshManager.addListener(this);
            updateMeshStatus(meshManager.getConnectedPeerCount());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (messageListener != null) messageListener.remove();
        if (roomStateListener != null) roomStateListener.remove();
        if (meshManager != null) meshManager.removeListener(this);
        if (presenceRunnable != null) presenceHandler.removeCallbacks(presenceRunnable);
        try { unregisterReceiver(privateMeshReceiver); } catch (Exception ignored) {}
    }

    private void sendOfflinePrivateVoice(File file) {
        try {
            byte[] fileBytes = new byte[(int) file.length()];
            FileInputStream fis = new FileInputStream(file);
            fis.read(fileBytes);
            fis.close();
            String base64Audio = android.util.Base64.encodeToString(fileBytes, android.util.Base64.NO_WRAP);
            String username = prefsManager.getUsername();
            MeshPacket packet = new MeshPacket(username, username, "PRIVATE", currentChannelKey, "VOICE:" + base64Audio, System.currentTimeMillis(), UUID.randomUUID().toString(), 3);
            meshManager.sendBroadcastPacket(packet);
            String path = saveToSessionFile(fileBytes);
            terminalLines.add("AUDIO:ME:" + path);
            adapter.notifyDataSetChanged();
            rvChat.setSelection(adapter.getCount() - 1);
        } catch (Exception e) { Log.e(TAG, "Voice send failed", e); }
    }
}