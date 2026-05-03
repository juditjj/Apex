package com.example.apex;

import android.content.Context;
import android.util.Log;
import java.util.List;
import java.util.Collections;


import com.google.android.gms.nearby.Nearby;
import com.google.android.gms.nearby.connection.AdvertisingOptions;
import com.google.android.gms.nearby.connection.ConnectionInfo;
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback;
import com.google.android.gms.nearby.connection.ConnectionResolution;
import com.google.android.gms.nearby.connection.ConnectionsClient;
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo;
import com.google.android.gms.nearby.connection.DiscoveryOptions;
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback;
import com.google.android.gms.nearby.connection.Payload;
import com.google.android.gms.nearby.connection.PayloadCallback;
import com.google.android.gms.nearby.connection.PayloadTransferUpdate;
import com.google.android.gms.nearby.connection.Strategy;
import com.google.gson.Gson;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MeshNetworkManager {

    private static MeshNetworkManager instance;
    private static final String TAG = "APEX_MESH_NET";
    private static final String SERVICE_ID = "com.example.apex.P2P_MESH";

    private ConnectionsClient connectionsClient;
    private final Gson gson = new Gson();

    private final Set<String> processedMessageIds = Collections.synchronizedSet(new HashSet<>());
    private final Map<String, String> connectedEndpoints = Collections.synchronizedMap(new HashMap<>());
    private Context context;

    // This device's own Nearby endpoint ID
    private String myEndpointId;

    private String localUsername;

    private boolean isAdvertising = false;
    private boolean isDiscovering = false;
    private boolean isConnecting = false;
    private boolean isInitialized = false;

    private final Set<MeshMessageListener> listeners = Collections.synchronizedSet(new HashSet<>());

    public interface MeshMessageListener {
        void onMessageReceived(MeshPacket packet);
        void onMeshStatusChanged(boolean isConnected, int peerCount);
    }

    private MeshNetworkManager() {}

    public static synchronized MeshNetworkManager getInstance() {
        if (instance == null) {
            instance = new MeshNetworkManager();
        }
        return instance;
    }

    public void init(Context context, String username) {
        Log.d(TAG, "=== MESH INIT ===");
        this.context = context.getApplicationContext();
        this.localUsername = username;
        this.connectionsClient = Nearby.getConnectionsClient(this.context);
        this.isInitialized = true;
    }

    public boolean isInitialized() {
        return isInitialized && connectionsClient != null;
    }

    public void startMesh() {
        if (connectionsClient == null || !isInitialized) return;
        stopMesh();
        startAdvertising();
        startDiscovery();
    }

    public void stopMesh() {
        if (connectionsClient == null) return;
        connectionsClient.stopAdvertising();
        connectionsClient.stopDiscovery();
        connectionsClient.stopAllEndpoints();
        connectedEndpoints.clear();
        isAdvertising = false;
        isDiscovering = false;
        isConnecting = false;
        notifyStatus();
    }

    public void addListener(MeshMessageListener listener) {
        listeners.add(listener);
        listener.onMeshStatusChanged(!connectedEndpoints.isEmpty(), connectedEndpoints.size());
    }

    public void removeListener(MeshMessageListener listener) {
        listeners.remove(listener);
    }

    private void startAdvertising() {
        if (isAdvertising) return;
        AdvertisingOptions options = new AdvertisingOptions.Builder()
                .setStrategy(Strategy.P2P_CLUSTER).build();

        connectionsClient.startAdvertising(localUsername, SERVICE_ID, connectionLifecycleCallback, options)
                .addOnSuccessListener(unused -> isAdvertising = true)
                .addOnFailureListener(e -> isAdvertising = false);
    }

    public void startDiscovery() {
        if (isDiscovering) return;
        DiscoveryOptions options = new DiscoveryOptions.Builder()
                .setStrategy(Strategy.P2P_CLUSTER).build();

        connectionsClient.startDiscovery(SERVICE_ID, endpointDiscoveryCallback, options)
                .addOnSuccessListener(unused -> isDiscovering = true)
                .addOnFailureListener(e -> isDiscovering = false);
    }

    private void requestConnection(String endpointId) {
        if (connectedEndpoints.containsKey(endpointId) || isConnecting) {
            return;
        }

        isConnecting = true;
        connectionsClient.requestConnection(localUsername, endpointId, connectionLifecycleCallback)
                .addOnFailureListener(e -> {
                    isConnecting = false;
                    startDiscovery();
                });
    }

    private final ConnectionLifecycleCallback connectionLifecycleCallback = new ConnectionLifecycleCallback() {
        @Override
        public void onConnectionInitiated(String endpointId, ConnectionInfo connectionInfo) {
            connectionsClient.stopDiscovery();
            isDiscovering = false;

            if (myEndpointId == null) {
                myEndpointId = endpointId;
                Log.d(TAG, "My endpoint ID set to: " + myEndpointId);
            }

            String peerName = connectionInfo.getEndpointName();
            connectedEndpoints.put(endpointId, peerName);

            connectionsClient.acceptConnection(endpointId, payloadCallback);
        }


        @Override
        public void onConnectionResult(String endpointId, ConnectionResolution result) {
            isConnecting = false;
            if (result.getStatus().isSuccess()) {
                notifyStatus();
            } else {
                connectedEndpoints.remove(endpointId);
            }
            startDiscovery();
        }

        @Override
        public void onDisconnected(String endpointId) {
            connectedEndpoints.remove(endpointId);
            notifyStatus();
            startDiscovery();
        }
    };

    private final EndpointDiscoveryCallback endpointDiscoveryCallback = new EndpointDiscoveryCallback() {
        @Override
        public void onEndpointFound(String endpointId, DiscoveredEndpointInfo info) {
            connectionsClient.stopDiscovery();
            isDiscovering = false;
            requestConnection(endpointId);
        }

        @Override
        public void onEndpointLost(String endpointId) {}
    };

    private final PayloadCallback payloadCallback = new PayloadCallback() {
        @Override
        public void onPayloadReceived(String endpointId, Payload payload) {
            if (payload.getType() == Payload.Type.BYTES && payload.asBytes() != null) {
                try {
                    String json = new String(payload.asBytes(), StandardCharsets.UTF_8);
                    MeshPacket packet = gson.fromJson(json, MeshPacket.class);
                    if (packet != null) processPacket(packet, endpointId);
                } catch (Exception e) {
                    Log.e(TAG, "Payload Error");
                }
            }
        }

        @Override
        public void onPayloadTransferUpdate(String endpointId, PayloadTransferUpdate update) {}
    };

    private void processPacket(MeshPacket packet, String sourceEndpointId) {
        if (packet == null || packet.getMessageId() == null) return;
        if (processedMessageIds.contains(packet.getMessageId())) return;

        processedMessageIds.add(packet.getMessageId());
        notifyPacket(packet);
        relayPacket(packet, sourceEndpointId);
    }

    public void sendBroadcastPacket(MeshPacket packet) {
        if (connectionsClient == null || connectedEndpoints.isEmpty()) {
            if (!isAdvertising && !isDiscovering) startMesh();
            return;
        }
        processedMessageIds.add(packet.getMessageId());
        String json = gson.toJson(packet);
        Payload payload = Payload.fromBytes(json.getBytes(StandardCharsets.UTF_8));
        connectionsClient.sendPayload(new ArrayList<>(connectedEndpoints.keySet()), payload);
    }

    public void sendPacket(MeshPacket packet, String targetEndpointId) {
        if (connectionsClient == null || targetEndpointId == null) {
            Log.w(TAG, "sendPacket failed: client or target is null");
            return;
        }

        // Avoid re-processing our own packet
        processedMessageIds.add(packet.getMessageId());

        String json = gson.toJson(packet);
        Payload payload = Payload.fromBytes(json.getBytes(StandardCharsets.UTF_8));

        connectionsClient.sendPayload(
                Collections.singletonList(targetEndpointId),
                payload
        );

        Log.d(TAG, "Packet sent directly to endpoint: " + targetEndpointId);
    }


    private void relayPacket(MeshPacket packet, String excludeEndpointId) {
        if (packet.getTtl() <= 0) return;

        MeshPacket relay = new MeshPacket(
                packet.getSenderName(),
                packet.getSenderName(),
                packet.getType(),
                "GLOBAL",
                packet.getContent(),
                packet.getTimestamp(),
                packet.getMessageId(),
                packet.getTtl() - 1
        );

        String json = gson.toJson(relay);
        Payload payload = Payload.fromBytes(json.getBytes(StandardCharsets.UTF_8));

        ArrayList<String> targets = new ArrayList<>();
        for (String endpoint : connectedEndpoints.keySet()) {
            if (!endpoint.equals(excludeEndpointId)) {
                targets.add(endpoint);
            }
        }

        if (!targets.isEmpty()) {
            connectionsClient.sendPayload(targets, payload);
        }
    }


    private void notifyPacket(MeshPacket packet) {
        synchronized (listeners) {
            for (MeshMessageListener listener : listeners) {
                listener.onMessageReceived(packet);
            }
        }
    }

    private void notifyStatus() {
        boolean connected = !connectedEndpoints.isEmpty();
        int count = connectedEndpoints.size();
        synchronized (listeners) {
            for (MeshMessageListener listener : listeners) {
                listener.onMeshStatusChanged(connected, count);
            }
        }
    }

    // --- ACCESSOR METHODS: Placed correctly at the bottom ---


    public int getConnectedPeerCount() {
        return connectedEndpoints.size();
    }
}
