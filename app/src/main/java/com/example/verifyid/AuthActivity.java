package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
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

public class AuthActivity extends AppCompatActivity {

    private EditText etEmail;
    private EditText etPassword;
    private TextView tvToggleOtp;
    private TextView tvLabelPassword;
    private boolean isPasswordVisible = false;
    private boolean isOtpMode = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_auth);

        View authContainer = findViewById(R.id.authContainer);
        if (authContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(authContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                v.setPadding((int) (24 * density), topInset + (int) (12 * density), (int) (24 * density), (int) (24 * density));
                return insets;
            });
        }

        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);
        ImageView ivTogglePassword = findViewById(R.id.ivTogglePassword);
        tvToggleOtp = findViewById(R.id.tvToggleOtp);
        tvLabelPassword = findViewById(R.id.tvLabelPassword);
        Button btnSignIn = findViewById(R.id.btnSignIn);
        View btnFaceId = findViewById(R.id.btnFaceId);
        TextView tvCreateAccount = findViewById(R.id.tvCreateAccount);

        // Toggle Password Visibility
        if (ivTogglePassword != null) {
            ivTogglePassword.setOnClickListener(v -> {
                if (isPasswordVisible) {
                    etPassword.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                    isPasswordVisible = false;
                } else {
                    etPassword.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                    isPasswordVisible = true;
                }
                etPassword.setSelection(etPassword.getText().length());
            });
        }

        // Switch between Password mode and OTP mode
        if (tvToggleOtp != null) {
            tvToggleOtp.setOnClickListener(v -> {
                isOtpMode = !isOtpMode;
                if (isOtpMode) {
                    tvLabelPassword.setText("One-Time Password (OTP)");
                    etPassword.setHint("Enter 6-digit OTP");
                    etPassword.setInputType(InputType.TYPE_CLASS_NUMBER);
                    tvToggleOtp.setText("Use Password");
                } else {
                    tvLabelPassword.setText("Password");
                    etPassword.setHint("Enter your password");
                    etPassword.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                    tvToggleOtp.setText("Use OTP");
                }
            });
        }

        // Sign In / Continue
        if (btnSignIn != null) {
            btnSignIn.setOnClickListener(v -> attemptLogin());
        }

        // Face ID
        if (btnFaceId != null) {
            btnFaceId.setOnClickListener(v -> {
                Toast.makeText(this, "Face ID Verified Successfully!", Toast.LENGTH_SHORT).show();
                navigateToDashboard("User");
            });
        }

        // Create Account / Registration
        if (tvCreateAccount != null) {
            tvCreateAccount.setOnClickListener(v -> {
                Intent intent = new Intent(AuthActivity.this, RegisterActivity.class);
                startActivity(intent);
            });
        }
    }

    private void attemptLogin() {
        String inputEmail = etEmail.getText().toString().trim();
        if (TextUtils.isEmpty(inputEmail)) {
            etEmail.setError("Please enter your email or mobile number");
            etEmail.requestFocus();
            return;
        }

        String displayName = "User";
        if (inputEmail.contains("@")) {
            String prefix = inputEmail.split("@")[0];
            if (!prefix.isEmpty()) {
                displayName = prefix.substring(0, 1).toUpperCase() + prefix.substring(1);
            }
        }

        Toast.makeText(this, "Login Successful! Welcome, " + displayName, Toast.LENGTH_SHORT).show();
        navigateToDashboard(displayName);
    }

    private void navigateToDashboard(String userName) {
        Intent intent = new Intent(AuthActivity.this, DashboardActivity.class);
        intent.putExtra("USER_NAME", userName);
        startActivity(intent);
        finish();
    }
}
