package com.example.apex;

import android.content.Intent;
import android.os.Bundle;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;

public class SettingsActivity extends AppCompatActivity {

    private PrefsManager prefsManager;
    private FirebaseFirestore db;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Ensure this layout file contains the bottomNavContainer with the circle on navSettings
        setContentView(R.layout.activity_settings);

        prefsManager = new PrefsManager(this);
        db = FirebaseFirestore.getInstance();

        initUI();
    }

    private void initUI() {
        TextView tvUserInfo = findViewById(R.id.tvUserInfo);
        if (tvUserInfo != null) {
            tvUserInfo.setText(prefsManager.getUsername().toUpperCase());
        }

        findViewById(R.id.btnLogout).setOnClickListener(v -> logout());
        findViewById(R.id.btnDeleteAccount).setOnClickListener(v -> showDeleteConfirmation());
        findViewById(R.id.btnAboutApp).setOnClickListener(v -> showAboutDialog());

        // ✅ PURGE PUBLIC CHAT BUTTON LOGIC
        findViewById(R.id.btnClearChats).setOnClickListener(v -> {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("PURGE PUBLIC CHATS")
                    .setMessage("This will permanently remove all public chat messages from this device only.")
                    .setPositiveButton("PURGE", (d, w) -> {
                        prefsManager.setPublicChatClearedAt(System.currentTimeMillis());
                        showPurgeConfirmation();
                    })
                    .setNegativeButton("CANCEL", null)
                    .show();
        });

        // Bottom navigation logic continues below
        FrameLayout navHome = findViewById(R.id.navHome);
        FrameLayout navSettings = findViewById(R.id.navSettings);

        navHome.setOnClickListener(v -> {
            Intent intent = new Intent(SettingsActivity.this, HomeHubActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(intent);
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            finish();
        });
    }

    private void showAboutDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("APEX - Disaster Communication Tool")
                .setMessage("When disasters strike and networks fail, APEX keeps you connected.\n\n" +
                        "🚨 **Emergency Communication** - Send messages when services and internet are down\n" +
                        "📢 **Critical Alerts** - Get important updates on the bulletin board\n" +
                        "📍 **Location Sharing** - Share your GPS location with rescue teams\n" +
                        "👥 **Group Coordination** - Stay in touch with family and neighbors\n" +
                        "🔋 **Low-Power Mode** - Works efficiently to save battery life\n\n" +
                        "Designed for earthquakes, floods, storms, blackouts, and any emergency situation where regular communication fails.")
                .setPositiveButton("UNDERSTOOD", null)
                .show();
    }

    private void showPurgeConfirmation() {
        new MaterialAlertDialogBuilder(this)
                .setMessage("Public chat history purged locally.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void showDeleteConfirmation() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("PERMANENT WIPE")
                .setMessage("This will terminate your Commander ID and erase all encrypted logs. This action is irreversible.")
                .setPositiveButton("CONFIRM WIPE", (d, w) -> startPermanentWipe())
                .setNegativeButton("ABORT", null)
                .show();
    }

    private void startPermanentWipe() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            db.collection("users").document(user.getUid()).delete()
                    .addOnSuccessListener(aVoid -> user.delete().addOnCompleteListener(task -> {
                        prefsManager.clear();
                        logout();
                    }));
        }
    }

    private void logout() {
        prefsManager.clear();
        FirebaseAuth.getInstance().signOut();
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
