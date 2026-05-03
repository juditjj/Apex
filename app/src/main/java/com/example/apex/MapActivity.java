package com.example.apex;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.firebase.firestore.DocumentChange;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;

import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import androidx.core.content.ContextCompat;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.compass.CompassOverlay;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;
import org.osmdroid.views.overlay.ScaleBarOverlay;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;


public class MapActivity extends AppCompatActivity {

    private MapView map;
    private TextView tvModeIndicator;
    private boolean isOnline;

    private FirebaseFirestore db;
    private FusedLocationProviderClient fusedLocationClient;
    private MyLocationNewOverlay locationOverlay;

    // For offline maps
    private boolean hasOfflineMaps = false;

    private String deviceId = UUID.randomUUID().toString().substring(0, 8);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // OSM Configuration
        Configuration.getInstance().load(getApplicationContext(),
                androidx.preference.PreferenceManager.getDefaultSharedPreferences(getApplicationContext()));

        setContentView(R.layout.activity_map);

        tvModeIndicator = findViewById(R.id.tvModeIndicator);
        map = findViewById(R.id.map);

        db = FirebaseFirestore.getInstance();
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        isOnline = getIntent().getBooleanExtra("IS_ONLINE", false);

        try {
            // Check for offline maps
            hasOfflineMaps = checkOfflineMapsAvailable();

            setupMapMode();

            // Handle incoming SOS from intent (when opening from notification)
            if (getIntent().hasExtra("SOS_LAT")) {
                double lat = getIntent().getDoubleExtra("SOS_LAT", 0.0);
                double lng = getIntent().getDoubleExtra("SOS_LNG", 0.0);
                String sender = getIntent().getStringExtra("SOS_SENDER");
                addSosMarker(sender, lat, lng, true);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Error initializing Map: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private boolean checkOfflineMapsAvailable() {
        // SIMPLE: Always false since we have no maps
        return false;
    }

    private void setupMapMode() {
        map.setVisibility(View.VISIBLE);
        map.setMultiTouchControls(true);
        map.getController().setZoom(16.0);

        if (isOnline) {
            tvModeIndicator.setText("MODE: GLOBAL (ONLINE)");
            map.setTileSource(TileSourceFactory.MAPNIK);
            listenForGlobalSOS();
        } else {
            // OFFLINE: Always GPS only
            tvModeIndicator.setText("MODE: LOCAL (GPS ONLY)");
            map.setTileSource(TileSourceFactory.DEFAULT_TILE_SOURCE);

            // Simple message
            Toast.makeText(this,
                    "GPS active - Emergency location sharing ready",
                    Toast.LENGTH_SHORT).show();
        }

        // GPS works in BOTH modes!
        setupLocationOverlay();
        addMapControls();
        centerOnUserLocation();
    }

    private void setupLocationOverlay() {
        // GPS provider works OFFLINE too!
        GpsMyLocationProvider provider = new GpsMyLocationProvider(this);
        provider.setLocationUpdateMinTime(1000); // 1 second updates
        provider.setLocationUpdateMinDistance(1); // 1 meter movement

        locationOverlay = new MyLocationNewOverlay(provider, map);
        locationOverlay.enableMyLocation();

            locationOverlay.enableFollowLocation();

        map.getOverlays().add(locationOverlay);
    }

    private void addMapControls() {
        // Add compass
        CompassOverlay compassOverlay = new CompassOverlay(this, map);
        compassOverlay.enableCompass();
        map.getOverlays().add(compassOverlay);

        // Add scale bar
        ScaleBarOverlay scaleBarOverlay = new ScaleBarOverlay(map);
        scaleBarOverlay.setCentred(true);
        scaleBarOverlay.setScaleBarOffset(
                getResources().getDisplayMetrics().widthPixels / 2,
                10
        );
        map.getOverlays().add(scaleBarOverlay);
    }

    private void centerOnUserLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.getLastLocation().addOnSuccessListener(location -> {
                if (location != null) {
                    GeoPoint userLocation = new GeoPoint(location.getLatitude(), location.getLongitude());
                    map.getController().animateTo(userLocation);
                }
            });
        }
    }

    private void listenForGlobalSOS() {
        if (!isOnline) return;

        db.collection("sos_alerts")
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(10)
                .addSnapshotListener((snapshots, e) -> {
                    if (e != null || snapshots == null) return;
                    for (DocumentChange dc : snapshots.getDocumentChanges()) {
                        if (dc.getType() == DocumentChange.Type.ADDED) {
                            String sender = dc.getDocument().getString("sender");
                            Double lat = dc.getDocument().getDouble("lat");
                            Double lng = dc.getDocument().getDouble("lng");

                            if (sender != null && lat != null && lng != null) {
                                addSosMarker(sender, lat, lng, false);
                            }
                        }
                    }
                });
    }


    // --- MESH SOS LISTENER ---
    public static class SosMapReceiver extends android.content.BroadcastReceiver {
        @Override
        public void onReceive(android.content.Context context, android.content.Intent intent) {
            String action = intent.getAction();
            android.util.Log.d("ApexSOS", "Map Receiver Triggered: " + action);

            // Forward to running activity
            android.content.Intent localIntent = new android.content.Intent("LOCAL_MAP_UPDATE");
            localIntent.putExtras(intent.getExtras());
            localIntent.setAction(action);
            androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(context).sendBroadcast(localIntent);
        }
    }

    // Local listener for SOS updates
    private final android.content.BroadcastReceiver localUpdateReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            String sender = intent.getStringExtra("SENDER");
            if ("com.example.apex.SOS_UPDATE".equals(action)) {
                double lat = intent.getDoubleExtra("LAT", 0.0);
                double lng = intent.getDoubleExtra("LNG", 0.0);

                // Update existing marker or create new one
                updateSosMarker(sender, lat, lng);

                // Show toast only if it's a new SOS
                if (!sosMarkers.containsKey(sender)) {
                    Toast.makeText(context, "SOS received from " + sender, Toast.LENGTH_SHORT).show();
                }
            } else if ("com.example.apex.SOS_CANCEL".equals(action)) {
                removeSosMarker(sender);
            }
        }
    };

    // New method to update marker without removing it
    private void updateSosMarker(String sender, double lat, double lng) {
        if (map == null) return;

        if (sosMarkers.containsKey(sender)) {
            // Update existing marker position
            Marker existingMarker = sosMarkers.get(sender);
            existingMarker.setPosition(new GeoPoint(lat, lng));
            existingMarker.setTitle("🚨 SOS: " + sender + " (UPDATED)");
        } else {
            // Create new marker
            addSosMarker(sender, lat, lng, false);
        }

        map.invalidate();
    }

    private final Map<String, Marker> sosMarkers = new HashMap<>();

    private void addSosMarker(String sender, double lat, double lng, boolean centerMap) {
        if (map == null) return;

        // Remove old marker if exists
        if (sosMarkers.containsKey(sender)) {
            map.getOverlays().remove(sosMarkers.get(sender));
            sosMarkers.remove(sender);
        }

        // Create new SOS marker
        Marker sosMarker = new Marker(map);
        GeoPoint sosLocation = new GeoPoint(lat, lng);
        sosMarker.setPosition(sosLocation);
        sosMarker.setTitle("🚨 SOS: " + sender);
        sosMarker.setSnippet("Tap for options");

        sosMarker.setIcon(ContextCompat.getDrawable(this, android.R.drawable.ic_dialog_alert));
        sosMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);

        // Make marker clickable with actions
        sosMarker.setOnMarkerClickListener((marker, mapView) -> {
            // Show options when SOS marker is tapped
            showSosOptions(sender, lat, lng);
            return true;
        });

        map.getOverlays().add(sosMarker);
        sosMarkers.put(sender, sosMarker);

        // Center map on SOS if requested
        if (centerMap) {
            map.getController().animateTo(sosLocation);
        }

        map.invalidate();

        // Show notification
        Toast.makeText(this, "SOS received from " + sender, Toast.LENGTH_SHORT).show();
    }

    private void showSosOptions(String sender, double lat, double lng) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("SOS: " + sender)
                .setMessage(String.format("Location: %.6f, %.6f", lat, lng))
                .setPositiveButton("NAVIGATE", (dialog, which) -> {
                    // Open in navigation app (works if user has offline maps in Google Maps)
                    try {
                        String uri = String.format("geo:%f,%f?q=%f,%f(%s)",
                                lat, lng, lat, lng, "SOS Location");
                        Intent intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri));
                        startActivity(intent);
                    } catch (Exception e) {
                        Toast.makeText(this, "No navigation app available", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("CLOSE", null)
                .setNeutralButton("CENTER MAP", (dialog, which) -> {
                    map.getController().animateTo(new GeoPoint(lat, lng));
                })
                .show();
    }

    private void removeSosMarker(String sender) {
        if (map != null && sosMarkers.containsKey(sender)) {
            Marker m = sosMarkers.get(sender);
            map.getOverlays().remove(m);
            sosMarkers.remove(sender);
            map.invalidate();

            Toast.makeText(this, "SOS cancelled: " + sender, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (map != null) {
            map.onResume();
            // Re-center on user when returning to map
            centerOnUserLocation();
        }

        // Register for SOS broadcasts
        android.content.IntentFilter filter = new android.content.IntentFilter();
        filter.addAction("com.example.apex.SOS_UPDATE");
        filter.addAction("com.example.apex.SOS_CANCEL");
        androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(this)
                .registerReceiver(localUpdateReceiver, filter);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (map != null) map.onPause();
        androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(this)
                .unregisterReceiver(localUpdateReceiver);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (locationOverlay != null) {
            locationOverlay.disableMyLocation();
            locationOverlay.disableFollowLocation();
        }
    }
}