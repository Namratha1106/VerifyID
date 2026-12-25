package com.example.verifyid;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.util.Patterns;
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

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RegisterActivity extends AppCompatActivity {

    private static final int MIN_PASSWORD_LENGTH = 8;

    private EditText etFullName;
    private EditText etEmail;
    private EditText etMobile;
    private EditText etPassword;
    private EditText etConfirmPassword;
    private Button btnRegister;

    private boolean isPasswordVisible = false;
    private boolean isConfirmPasswordVisible = false;
    private boolean isRegistering = false;

    private DatabaseHelper databaseHelper;
    private ExecutorService registerExecutor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        SessionManager sessionManager = new SessionManager(this);
        if (sessionManager.isLoggedIn() && sessionManager.getUserId() > 0) {
            Intent intent = new Intent(RegisterActivity.this, DashboardActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return;
        }

        setContentView(R.layout.activity_register);

        databaseHelper = DatabaseHelper.getInstance(this);
        registerExecutor = Executors.newSingleThreadExecutor();

        View registerContainer = findViewById(R.id.registerContainer);
        if (registerContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(registerContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int horizontal = (int) (24 * density);
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                int bottomInset = Math.max(systemBars.bottom, (int) (24 * density));
                v.setPadding(horizontal, topInset + (int) (12 * density), horizontal, bottomInset);
                return insets;
            });
        }

        etFullName = findViewById(R.id.etFullName);
        etEmail = findViewById(R.id.etEmail);
        etMobile = findViewById(R.id.etMobile);
        etPassword = findViewById(R.id.etPassword);
        etConfirmPassword = findViewById(R.id.etConfirmPassword);

        ImageView ivTogglePassword = findViewById(R.id.ivTogglePassword);
        ImageView ivToggleConfirmPassword = findViewById(R.id.ivToggleConfirmPassword);
        btnRegister = findViewById(R.id.btnRegister);
        TextView tvLoginLink = findViewById(R.id.tvLoginLink);

        setupPasswordToggle(etPassword, ivTogglePassword, false);
        setupPasswordToggle(etConfirmPassword, ivToggleConfirmPassword, true);

        if (btnRegister != null) {
            btnRegister.setOnClickListener(v -> attemptRegister());
        }

        if (tvLoginLink != null) {
            tvLoginLink.setOnClickListener(v -> navigateToLogin());
        }
    }

    private void setupPasswordToggle(EditText field, ImageView toggle, boolean isConfirmField) {
        if (field == null || toggle == null) {
            return;
        }
        final Typeface originalTypeface = field.getTypeface();
        toggle.setContentDescription(isConfirmField ? "Show confirm password" : "Show password");
        toggle.setOnClickListener(v -> {
            int selection = field.getSelectionEnd();
            boolean currentlyVisible = isConfirmField ? isConfirmPasswordVisible : isPasswordVisible;
            boolean nextVisible = !currentlyVisible;

            if (isConfirmField) {
                isConfirmPasswordVisible = nextVisible;
            } else {
                isPasswordVisible = nextVisible;
            }

            if (nextVisible) {
                field.setTransformationMethod(HideReturnsTransformationMethod.getInstance());
                toggle.setContentDescription(isConfirmField ? "Hide confirm password" : "Hide password");
            } else {
                field.setTransformationMethod(PasswordTransformationMethod.getInstance());
                toggle.setContentDescription(isConfirmField ? "Show confirm password" : "Show password");
            }

            if (originalTypeface != null) {
                field.setTypeface(originalTypeface);
            }
            int maxLen = field.getText() != null ? field.getText().length() : 0;
            field.setSelection(Math.max(0, Math.min(selection >= 0 ? selection : maxLen, maxLen)));
        });
    }

    private void attemptRegister() {
        if (isRegistering
                || etFullName == null
                || etEmail == null
                || etMobile == null
                || etPassword == null
                || etConfirmPassword == null) {
            return;
        }

        String fullName = etFullName.getText() != null ? etFullName.getText().toString().trim() : "";
        String email = etEmail.getText() != null ? etEmail.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
        String mobile = etMobile.getText() != null ? etMobile.getText().toString().trim() : "";
        // Kept trimmed to match AuthActivity; change both together if allowing leading/trailing spaces.
        String password = etPassword.getText() != null ? etPassword.getText().toString().trim() : "";
        String confirmPassword = etConfirmPassword.getText() != null ? etConfirmPassword.getText().toString().trim() : "";

        if (TextUtils.isEmpty(fullName) || fullName.length() < 2) {
            etFullName.setError("Please enter your full name (at least 2 characters)");
            etFullName.requestFocus();
            return;
        }

        if (TextUtils.isEmpty(email) || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            etEmail.setError("Please enter a valid email address");
            etEmail.requestFocus();
            return;
        }

        String digitsOnly = mobile.replaceAll("[^0-9]", "");
        if (!mobile.matches("^\\+?[0-9][0-9\\s-]*[0-9]$")
                || digitsOnly.length() < 10
                || digitsOnly.length() > 15) {
            etMobile.setError("Please enter a valid mobile number (10–15 digits)");
            etMobile.requestFocus();
            return;
        }

        if (!isValidPassword(password)) {
            etPassword.setError("Use at least " + MIN_PASSWORD_LENGTH + " characters with a letter and a number");
            etPassword.requestFocus();
            return;
        }

        if (!password.equals(confirmPassword)) {
            etConfirmPassword.setError("Passwords do not match");
            etConfirmPassword.requestFocus();
            return;
        }

        if (registerExecutor == null || registerExecutor.isShutdown()) {
            return;
        }

        isRegistering = true;
        if (btnRegister != null) {
            btnRegister.setEnabled(false);
        }

        registerExecutor.execute(() -> {
            boolean emailExists = false;
            boolean mobileExists = false;
            boolean success = false;
            boolean dbError = false;

            try {
                emailExists = databaseHelper.isEmailExists(email);
                if (!emailExists) {
                    mobileExists = databaseHelper.isMobileExists(mobile);
                }
                if (!emailExists && !mobileExists) {
                    success = databaseHelper.registerUser(fullName, email, mobile, password);
                }
            } catch (Exception ignored) {
                dbError = true;
            }

            final boolean finalEmailExists = emailExists;
            final boolean finalMobileExists = mobileExists;
            final boolean finalSuccess = success;
            final boolean finalDbError = dbError;

            runOnUiThread(() -> {
                isRegistering = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (btnRegister != null) {
                    btnRegister.setEnabled(true);
                }

                if (finalDbError) {
                    Toast.makeText(this, "Registration failed due to a storage error. Please try again.", Toast.LENGTH_SHORT).show();
                } else if (finalEmailExists) {
                    etEmail.setError("An account with this email already exists");
                    etEmail.requestFocus();
                    Toast.makeText(this, "Registration failed: Email already registered", Toast.LENGTH_SHORT).show();
                } else if (finalMobileExists) {
                    etMobile.setError("An account with this mobile number already exists");
                    etMobile.requestFocus();
                    Toast.makeText(this, "Registration failed: Mobile number already registered", Toast.LENGTH_SHORT).show();
                } else if (finalSuccess) {
                    etPassword.setText("");
                    etConfirmPassword.setText("");
                    Toast.makeText(this, "Account created successfully! Please sign in.", Toast.LENGTH_LONG).show();
                    navigateToLogin();
                } else {
                    Toast.makeText(this, "Registration failed. Please try again.", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private boolean isValidPassword(String password) {
        if (TextUtils.isEmpty(password) || password.length() < MIN_PASSWORD_LENGTH) {
            return false;
        }
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isLetter(c)) hasLetter = true;
            if (Character.isDigit(c)) hasDigit = true;
            if (hasLetter && hasDigit) return true;
        }
        return false;
    }

    private void navigateToLogin() {
        Intent intent = new Intent(RegisterActivity.this, AuthActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (registerExecutor != null && !registerExecutor.isShutdown()) {
            // shutdown() allows any in-flight SQLite registration write to finish cleanly
            registerExecutor.shutdown();
        }
    }
}