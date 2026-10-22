package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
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

    private String userName = "Alex Morgan";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);

        View profileContainer = findViewById(R.id.profileContainer);
        if (profileContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(profileContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                v.setPadding((int) (20 * density), topInset + (int) (12 * density), (int) (20 * density), (int) (24 * density));
                return insets;
            });
        }

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }

        TextView tvProfileName = findViewById(R.id.tvProfileName);
        if (getIntent().hasExtra("USER_NAME")) {
            String name = getIntent().getStringExtra("USER_NAME");
            if (name != null && !name.trim().isEmpty()) {
                userName = name;
            }
        }
        if (tvProfileName != null) {
            tvProfileName.setText(userName);
        }

        // Row Listeners
        View rowPassword = findViewById(R.id.rowPassword);
        View rowPrivacy = findViewById(R.id.rowPrivacy);
        View rowHelp = findViewById(R.id.rowHelp);
        View rowReplay = findViewById(R.id.rowReplay);
        View rowPreviewRisk = findViewById(R.id.rowPreviewRisk);
        View rowLogout = findViewById(R.id.rowLogout);

        if (rowPassword != null) {
            rowPassword.setOnClickListener(v -> 
                Toast.makeText(this, "Password & Security Settings", Toast.LENGTH_SHORT).show()
            );
        }

        if (rowPrivacy != null) {
            rowPrivacy.setOnClickListener(v -> 
                Toast.makeText(this, "Privacy Settings", Toast.LENGTH_SHORT).show()
            );
        }

        if (rowHelp != null) {
            rowHelp.setOnClickListener(v -> 
                Toast.makeText(this, "Help & Support Guidelines", Toast.LENGTH_SHORT).show()
            );
        }

        if (rowReplay != null) {
            rowReplay.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, MainActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                finish();
            });
        }

        if (rowPreviewRisk != null) {
            rowPreviewRisk.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, VerificationReportActivity.class);
                intent.putExtra("DOCUMENT_NAME", "Passport");
                intent.putExtra("SCORE", 18);
                intent.putExtra("STATUS", "High Risk");
                startActivity(intent);
            });
        }

        if (rowLogout != null) {
            rowLogout.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, AuthActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                finish();
            });
        }

        // Bottom Navigation
        setupBottomNavigation();
    }

    private void setupBottomNavigation() {
        LinearLayout navHome = findViewById(R.id.navHome);
        LinearLayout navVerify = findViewById(R.id.navVerify);
        LinearLayout navHistory = findViewById(R.id.navHistory);

        if (navHome != null) {
            navHome.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, DashboardActivity.class);
                intent.putExtra("USER_NAME", userName);
                startActivity(intent);
                finish();
            });
        }

        if (navVerify != null) {
            navVerify.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, DocumentSelectActivity.class);
                startActivity(intent);
            });
        }

        if (navHistory != null) {
            navHistory.setOnClickListener(v -> {
                Intent intent = new Intent(ProfileActivity.this, HistoryActivity.class);
                startActivity(intent);
            });
        }
    }
}
