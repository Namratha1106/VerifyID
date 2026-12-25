package com.example.verifyid;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AuthActivity extends AppCompatActivity {

    private static final String PREFS_THROTTLE = "VerifyIdAuthThrottle";
    private static final String KEY_FAILED_ATTEMPTS = "failed_attempts";
    private static final String KEY_LOCKOUT_UNTIL_MS = "lockout_until_ms";
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final long LOCKOUT_DURATION_MS = 30_000L;

    private EditText etEmail;
    private EditText etPassword;
    private Button btnSignIn;
    private boolean isPasswordVisible = false;
    private boolean isAuthenticating = false;

    private DatabaseHelper databaseHelper;
    private SessionManager sessionManager;
    private SharedPreferences throttlePrefs;
    private ExecutorService authExecutor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        databaseHelper = DatabaseHelper.getInstance(this);
        sessionManager = new SessionManager(this);

        // Require both login flag and valid positive userId before skipping sign-in
        if (sessionManager.isLoggedIn() && sessionManager.getUserId() > 0) {
            navigateToDashboard(safeUserName(sessionManager.getUserName()));
            return;
        }

        setContentView(R.layout.activity_auth);

        throttlePrefs = getSharedPreferences(PREFS_THROTTLE, MODE_PRIVATE);
        authExecutor = Executors.newSingleThreadExecutor();

        View authContainer = findViewById(R.id.authContainer);
        if (authContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(authContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int horizontal = (int) (24 * density);
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                int bottomInset = Math.max(systemBars.bottom, (int) (24 * density));
                v.setPadding(horizontal, topInset + (int) (12 * density), horizontal, bottomInset);
                return insets;
            });
        }

        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);
        ImageView ivTogglePassword = findViewById(R.id.ivTogglePassword);
        TextView tvForgotPassword = findViewById(R.id.tvForgotPassword);
        btnSignIn = findViewById(R.id.btnSignIn);
        TextView tvCreateAccount = findViewById(R.id.tvCreateAccount);

        if (ivTogglePassword != null && etPassword != null) {
            final Typeface originalTypeface = etPassword.getTypeface();
            ivTogglePassword.setContentDescription("Show password");
            ivTogglePassword.setOnClickListener(v -> {
                int selection = etPassword.getSelectionEnd();
                if (isPasswordVisible) {
                    etPassword.setTransformationMethod(PasswordTransformationMethod.getInstance());
                    isPasswordVisible = false;
                    ivTogglePassword.setContentDescription("Show password");
                } else {
                    etPassword.setTransformationMethod(HideReturnsTransformationMethod.getInstance());
                    isPasswordVisible = true;
                    ivTogglePassword.setContentDescription("Hide password");
                }
                if (originalTypeface != null) {
                    etPassword.setTypeface(originalTypeface);
                }
                int maxLen = etPassword.getText() != null ? etPassword.getText().length() : 0;
                etPassword.setSelection(Math.max(0, Math.min(selection >= 0 ? selection : maxLen, maxLen)));
            });
        }

        if (tvForgotPassword != null) {
            tvForgotPassword.setOnClickListener(v ->
                    Toast.makeText(
                            this,
                            "Password reset via OTP/Email will be available soon when OTP verification is introduced.",
                            Toast.LENGTH_LONG
                    ).show()
            );
        }

        if (btnSignIn != null) {
            btnSignIn.setOnClickListener(v -> attemptLogin());
        }

        if (tvCreateAccount != null) {
            tvCreateAccount.setOnClickListener(v -> {
                Intent intent = new Intent(AuthActivity.this, RegisterActivity.class);
                startActivity(intent);
            });
        }
    }

    private void attemptLogin() {
        if (isAuthenticating || etEmail == null || etPassword == null) {
            return;
        }

        long now = System.currentTimeMillis();
        long lockoutUntil = throttlePrefs != null ? throttlePrefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L) : 0L;
        if (lockoutUntil > now) {
            long secondsLeft = Math.max(1L, (lockoutUntil - now + 999L) / 1000L);
            Toast.makeText(
                    this,
                    "Too many failed attempts. Please wait " + secondsLeft + "s and try again.",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        String inputEmail = etEmail.getText() != null ? etEmail.getText().toString().trim() : "";
        // Kept trimmed to match existing registration flow; align both files together if allowing edge spaces.
        String password = etPassword.getText() != null ? etPassword.getText().toString().trim() : "";

        if (TextUtils.isEmpty(inputEmail)) {
            etEmail.setError("Please enter your email or mobile number");
            etEmail.requestFocus();
            return;
        }

        if (TextUtils.isEmpty(password)) {
            etPassword.setError("Please enter your password");
            etPassword.requestFocus();
            return;
        }

        if (authExecutor == null || authExecutor.isShutdown()) {
            return;
        }

        isAuthenticating = true;
        if (btnSignIn != null) {
            btnSignIn.setEnabled(false);
        }

        authExecutor.execute(() -> {
            DatabaseHelper.UserRecordModel user = null;
            try {
                user = databaseHelper.authenticateUser(inputEmail, password);
            } catch (Exception ignored) {
            }

            final DatabaseHelper.UserRecordModel authResult = user;
            runOnUiThread(() -> {
                isAuthenticating = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (btnSignIn != null) {
                    btnSignIn.setEnabled(true);
                }

                if (authResult != null && authResult.id > 0) {
                    clearThrottle();
                    String displayName = safeUserName(authResult.fullName);
                    sessionManager.createLoginSession(
                            authResult.id,
                            displayName,
                            authResult.email != null ? authResult.email : "",
                            authResult.mobile != null ? authResult.mobile : ""
                    );
                    etPassword.setText("");
                    Toast.makeText(this, "Login Successful! Welcome, " + displayName, Toast.LENGTH_SHORT).show();
                    navigateToDashboard(displayName);
                } else {
                    recordFailedAttempt();
                    // Generic error prevents account enumeration (never reveal whether account exists)
                    etPassword.setError("Invalid email/mobile or password");
                    etPassword.requestFocus();
                    Toast.makeText(this, "Invalid email/mobile or password.", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void recordFailedAttempt() {
        if (throttlePrefs == null) {
            return;
        }
        int attempts = throttlePrefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1;
        SharedPreferences.Editor editor = throttlePrefs.edit();
        if (attempts >= MAX_FAILED_ATTEMPTS) {
            editor.putInt(KEY_FAILED_ATTEMPTS, 0);
            editor.putLong(KEY_LOCKOUT_UNTIL_MS, System.currentTimeMillis() + LOCKOUT_DURATION_MS);
            Toast.makeText(this, "Too many failed attempts. Sign-in locked for 30 seconds.", Toast.LENGTH_LONG).show();
        } else {
            editor.putInt(KEY_FAILED_ATTEMPTS, attempts);
        }
        editor.apply();
    }

    private void clearThrottle() {
        if (throttlePrefs != null) {
            throttlePrefs.edit()
                    .remove(KEY_FAILED_ATTEMPTS)
                    .remove(KEY_LOCKOUT_UNTIL_MS)
                    .apply();
        }
    }

    private String safeUserName(String raw) {
        return !TextUtils.isEmpty(raw) && !TextUtils.isEmpty(raw.trim()) ? raw.trim() : "User";
    }

    private void navigateToDashboard(String userName) {
        Intent intent = new Intent(AuthActivity.this, DashboardActivity.class);
        intent.putExtra("USER_NAME", safeUserName(userName));
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (authExecutor != null && !authExecutor.isShutdown()) {
            authExecutor.shutdownNow();
        }
    }
}