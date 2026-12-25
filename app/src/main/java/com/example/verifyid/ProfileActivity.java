package com.example.verifyid;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class ProfileActivity extends AppCompatActivity {

    private SessionManager sessionManager;
    private TextView tvProfileName;
    private AlertDialog logoutDialog;
    private String userName = "User";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        sessionManager = new SessionManager(this);
        if (!ensureAuthenticated()) {
            return;
        }

        setContentView(R.layout.activity_profile);

        View profileContainer = findViewById(R.id.profileContainer);
        if (profileContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(profileContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int horizontal = (int) (20 * density);
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                int bottomInset = Math.max(systemBars.bottom, (int) (24 * density));
                v.setPadding(horizontal, topInset + (int) (12 * density), horizontal, bottomInset);
                return insets;
            });
        }

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }

        tvProfileName = findViewById(R.id.tvProfileName);
        updateProfileName();

        View rowPassword = findViewById(R.id.rowPassword);
        View rowPrivacy = findViewById(R.id.rowPrivacy);
        View rowHelp = findViewById(R.id.rowHelp);
        View rowReplay = findViewById(R.id.rowReplay);
        View rowPreviewRisk = findViewById(R.id.rowPreviewRisk);
        View rowLogout = findViewById(R.id.rowLogout);

        if (rowPassword != null) {
            rowPassword.setOnClickListener(v ->
                    Toast.makeText(this, "Password & security settings are not available in this version.", Toast.LENGTH_SHORT).show()
            );
        }

        if (rowPrivacy != null) {
            rowPrivacy.setOnClickListener(v ->
                    Toast.makeText(this, "Manage saved scan history from the History tab.", Toast.LENGTH_SHORT).show()
            );
        }

        if (rowHelp != null) {
            rowHelp.setOnClickListener(v ->
                    Toast.makeText(this, "Tip: Ensure clear lighting and all 4 document corners are visible when scanning.", Toast.LENGTH_LONG).show()
            );
        }

        if (rowReplay != null) {
            rowReplay.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, MainActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                intent.putExtra("REPLAY_ONBOARDING", true);
                startActivity(intent);
                finish();
            });
        }

        if (rowPreviewRisk != null) {
            boolean isDebuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
            if (isDebuggable) {
                rowPreviewRisk.setVisibility(View.VISIBLE);
                rowPreviewRisk.setOnClickListener(v -> {
                    Intent intent = new Intent(ProfileActivity.this, VerificationReportActivity.class);
                    intent.putExtra("DOCUMENT_NAME", "Passport (Sample)");
                    intent.putExtra("SCORE", 18);
                    intent.putExtra("STATUS", "High Risk");
                    startActivity(intent);
                });
            } else {
                rowPreviewRisk.setVisibility(View.GONE);
            }
        }

        if (rowLogout != null) {
            rowLogout.setOnClickListener(v -> showLogoutConfirmation());
        }

        setupBottomNavigation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!ensureAuthenticated()) {
            return;
        }
        updateProfileName();
    }

    private boolean ensureAuthenticated() {
        if (sessionManager == null || !sessionManager.isLoggedIn() || sessionManager.getUserId() <= 0) {
            Intent intent = new Intent(ProfileActivity.this, AuthActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return false;
        }
        String sessionName = sessionManager.getUserName();
        userName = (!TextUtils.isEmpty(sessionName) && !TextUtils.isEmpty(sessionName.trim()))
                ? sessionName.trim()
                : "User";
        return true;
    }

    private void updateProfileName() {
        if (tvProfileName != null) {
            tvProfileName.setText(userName);
        }
    }

    private void showLogoutConfirmation() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (logoutDialog != null && logoutDialog.isShowing()) {
            logoutDialog.dismiss();
        }
        logoutDialog = new AlertDialog.Builder(this)
                .setTitle("Sign Out")
                .setMessage("Are you sure you want to sign out of VerifyID?")
                .setPositiveButton("Sign Out", (dialog, which) -> {
                    if (sessionManager != null) {
                        sessionManager.logout();
                        VerificationSessionManager.clearAllSessions();
                    }
                    Intent intent = new Intent(ProfileActivity.this, AuthActivity.class);
                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void setupBottomNavigation() {
        LinearLayout navHome = findViewById(R.id.navHome);
        LinearLayout navVerify = findViewById(R.id.navVerify);
        LinearLayout navHistory = findViewById(R.id.navHistory);

        if (navHome != null) {
            navHome.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, DashboardActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
                finish();
            });
        }

        if (navVerify != null) {
            navVerify.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, DocumentSelectActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
            });
        }

        if (navHistory != null) {
            navHistory.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, HistoryActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
            });
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (logoutDialog != null && logoutDialog.isShowing()) {
            logoutDialog.dismiss();
        }
        logoutDialog = null;
    }
}