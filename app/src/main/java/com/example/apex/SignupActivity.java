package com.example.apex;

import android.app.ProgressDialog; // For loading state
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.HashMap;
import java.util.Map;

public class SignupActivity extends AppCompatActivity {

    private EditText etUsername, etEmail, etPassword;
    private Button btnRegister;
    private TextView tvLoginLink;
    private FirebaseAuth mAuth;
    private FirebaseFirestore db;
    private ProgressDialog loadingBar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_signup);

        mAuth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();
        loadingBar = new ProgressDialog(this);

        etUsername = findViewById(R.id.etUsername);
        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);
        btnRegister = findViewById(R.id.btnRegister);
        tvLoginLink = findViewById(R.id.tvLoginLink);

        btnRegister.setOnClickListener(v -> checkUsernameAndRegister());

        // This closes Signup and reveals the Login page (MainActivity)
        tvLoginLink.setOnClickListener(v -> finish());
    }

    private void checkUsernameAndRegister() {
        String username = etUsername.getText().toString().trim();
        String email = etEmail.getText().toString().trim();
        String password = etPassword.getText().toString().trim();

        if (TextUtils.isEmpty(username)) {
            etUsername.setError("Username is required");
            return;
        }
        if (TextUtils.isEmpty(email)) {
            etEmail.setError("Email is required");
            return;
        }
        if (password.length() < 6) {
            etPassword.setError("Password must be at least 6 characters");
            return;
        }

        loadingBar.setTitle("Creating Account");
        loadingBar.setMessage("Checking availability...");
        loadingBar.setCanceledOnTouchOutside(false);
        loadingBar.show();

        // VALIDATION: Ensure username is unique in Firestore
        db.collection("users")
                .whereEqualTo("username", username)
                .get()
                .addOnSuccessListener(querySnapshot -> {
                    if (!querySnapshot.isEmpty()) {
                        loadingBar.dismiss();
                        etUsername.setError("This username is already taken");
                        Toast.makeText(this, "Please choose another username", Toast.LENGTH_SHORT).show();
                    } else {
                        // Username is clear, proceed to Auth registration
                        performFirebaseRegistration(username, email, password);
                    }
                })
                .addOnFailureListener(e -> {
                    loadingBar.dismiss();
                    Toast.makeText(this, "Database error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
    }

    private void performFirebaseRegistration(String username, String email, String password) {
        loadingBar.setMessage("Registering user...");
        mAuth.createUserWithEmailAndPassword(email, password)
                .addOnCompleteListener(this, task -> {
                    if (task.isSuccessful()) {
                        FirebaseUser user = mAuth.getCurrentUser();
                        if (user != null) {
                            saveUserToFirestore(user, username, email);
                        }
                    } else {
                        loadingBar.dismiss();
                        // Firebase handles existing emails automatically here
                        String error = task.getException() != null ? task.getException().getMessage() : "Registration failed";
                        Toast.makeText(SignupActivity.this, error, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void saveUserToFirestore(FirebaseUser user, String username, String email) {
        Map<String, Object> userData = new HashMap<>();
        userData.put("username", username);
        userData.put("email", email);
        userData.put("uid", user.getUid());

        db.collection("users").document(user.getUid())
                .set(userData)
                .addOnSuccessListener(aVoid -> sendVerification(user))
                .addOnFailureListener(e -> {
                    loadingBar.dismiss();
                    Toast.makeText(SignupActivity.this, "Storage Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
    }

    private void sendVerification(FirebaseUser user) {
        user.sendEmailVerification()
                .addOnCompleteListener(task -> {
                    loadingBar.dismiss();
                    if (task.isSuccessful()) {
                        Toast.makeText(SignupActivity.this, "Verification email sent. Check your inbox.", Toast.LENGTH_LONG).show();
                    }
                    mAuth.signOut(); // Ensure they log in fresh after verifying
                    finish();
                });
    }
}