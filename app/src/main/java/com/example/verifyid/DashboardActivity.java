package com.example.verifyid;

import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class DashboardActivity extends AppCompatActivity {

    private ScrollView dashboardScrollView;
    private TextView tvGreeting;
    private TextView tvNavHome;
    private TextView tvNavVerify;
    private TextView tvNavHistory;
    private TextView tvNavProfile;
    private String userName = "User";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dashboard);

        View dashboardContent = findViewById(R.id.dashboardContent);
        if (dashboardContent != null) {
            ViewCompat.setOnApplyWindowInsetsListener(dashboardContent, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                v.setPadding((int) (20 * density), topInset + (int) (12 * density), (int) (20 * density), (int) (24 * density));
                return insets;
            });
        }

        dashboardScrollView = findViewById(R.id.dashboardScrollView);
        tvGreeting = findViewById(R.id.tvGreeting);

        if (getIntent().hasExtra("USER_NAME")) {
            String name = getIntent().getStringExtra("USER_NAME");
            if (name != null && !name.trim().isEmpty()) {
                userName = name;
            }
        }
        if (tvGreeting != null) {
            tvGreeting.setText("Hello, " + userName + " 👋");
        }

        // Header Icons
        ImageView ivBell = findViewById(R.id.ivBell);
        ImageView ivProfileHeader = findViewById(R.id.ivProfileHeader);

        if (ivBell != null) {
            ivBell.setOnClickListener(v -> 
                Toast.makeText(this, "No new security notifications", Toast.LENGTH_SHORT).show()
            );
        }

        if (ivProfileHeader != null) {
            ivProfileHeader.setOnClickListener(v -> {
                Intent intent = new Intent(DashboardActivity.this, ProfileActivity.class);
                intent.putExtra("USER_NAME", userName);
                startActivity(intent);
            });
        }

        // Primary Verify Action Button inside Verification Card -> Navigates directly to Document Selection
        Button btnContinueVerification = findViewById(R.id.btnContinueVerification);
        if (btnContinueVerification != null) {
            btnContinueVerification.setOnClickListener(v -> {
                Intent intent = new Intent(DashboardActivity.this, DocumentSelectActivity.class);
                startActivity(intent);
            });
        }

        // Quick Actions: Scan QR, My Documents, Help & Support
        View cardQrScan = findViewById(R.id.cardQrScan);
        View cardMyDocuments = findViewById(R.id.cardMyDocuments);
        View cardHelpGuide = findViewById(R.id.cardHelpGuide);

        if (cardQrScan != null) {
            cardQrScan.setOnClickListener(v -> {
                Intent intent = new Intent(DashboardActivity.this, QrScannerActivity.class);
                startActivity(intent);
            });
        }

        if (cardMyDocuments != null) {
            cardMyDocuments.setOnClickListener(v -> {
                Intent intent = new Intent(DashboardActivity.this, DocumentSelectActivity.class);
                startActivity(intent);
            });
        }

        if (cardHelpGuide != null) {
            cardHelpGuide.setOnClickListener(v -> 
                Toast.makeText(this, "Verification Guide: Ensure clear lighting and all 4 corners visible.", Toast.LENGTH_LONG).show()
            );
        }

        // Recent Verifications Items
        View itemPanCard = findViewById(R.id.itemPanCard);
        View itemAadhaarCard = findViewById(R.id.itemAadhaarCard);

        if (itemPanCard != null) {
            itemPanCard.setOnClickListener(v -> showReportDialog("PAN Card", "Verified", 96, "28 Sep 2026", "#VER-9842", true));
        }

        if (itemAadhaarCard != null) {
            itemAadhaarCard.setOnClickListener(v -> showReportDialog("Aadhaar Card", "Needs Review", 82, "21 Sep 2026", "#VER-9104", false));
        }

        // Bottom Navigation Bar
        setupBottomNavigation();
    }

    private void setupBottomNavigation() {
        LinearLayout navHome = findViewById(R.id.navHome);
        LinearLayout navVerify = findViewById(R.id.navVerify);
        LinearLayout navHistory = findViewById(R.id.navHistory);
        LinearLayout navProfile = findViewById(R.id.navProfile);

        tvNavHome = findViewById(R.id.tvNavHome);
        tvNavVerify = findViewById(R.id.tvNavVerify);
        tvNavHistory = findViewById(R.id.tvNavHistory);
        tvNavProfile = findViewById(R.id.tvNavProfile);

        if (navHome != null) {
            navHome.setOnClickListener(v -> {
                highlightBottomNavTab(0);
                if (dashboardScrollView != null) {
                    dashboardScrollView.smoothScrollTo(0, 0);
                }
            });
        }

        if (navVerify != null) {
            navVerify.setOnClickListener(v -> {
                highlightBottomNavTab(1);
                Intent intent = new Intent(DashboardActivity.this, DocumentSelectActivity.class);
                startActivity(intent);
            });
        }

        if (navHistory != null) {
            navHistory.setOnClickListener(v -> {
                highlightBottomNavTab(2);
                Intent intent = new Intent(DashboardActivity.this, HistoryActivity.class);
                startActivity(intent);
            });
        }

        if (navProfile != null) {
            navProfile.setOnClickListener(v -> {
                highlightBottomNavTab(3);
                Intent intent = new Intent(DashboardActivity.this, ProfileActivity.class);
                intent.putExtra("USER_NAME", userName);
                startActivity(intent);
            });
        }
    }

    private void highlightBottomNavTab(int tabIndex) {
        int colorActive = getResources().getColor(R.color.brand_blue);
        int colorInactive = getResources().getColor(R.color.text_secondary);

        if (tvNavHome != null) tvNavHome.setTextColor(tabIndex == 0 ? colorActive : colorInactive);
        if (tvNavVerify != null) tvNavVerify.setTextColor(tabIndex == 1 ? colorActive : colorInactive);
        if (tvNavHistory != null) tvNavHistory.setTextColor(tabIndex == 2 ? colorActive : colorInactive);
        if (tvNavProfile != null) tvNavProfile.setTextColor(tabIndex == 3 ? colorActive : colorInactive);
    }

    private void showReportDialog(String docName, String status, int score, String date, String id, boolean isVerified) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_verification_report);

        TextView tvReportDocName = dialog.findViewById(R.id.tvReportDocName);
        TextView tvReportStatusPill = dialog.findViewById(R.id.tvReportStatusPill);
        TextView tvReportDate = dialog.findViewById(R.id.tvReportDate);
        TextView tvReportScore = dialog.findViewById(R.id.tvReportScore);
        ProgressBar pbReportScore = dialog.findViewById(R.id.pbReportScore);
        Button btnCloseReport = dialog.findViewById(R.id.btnCloseReport);

        if (tvReportDocName != null) tvReportDocName.setText(docName);
        if (tvReportDate != null) tvReportDate.setText(status + " on " + date + " • ID: " + id);
        if (tvReportScore != null) tvReportScore.setText(score + " / 100");
        if (pbReportScore != null) pbReportScore.setProgress(score);

        if (tvReportStatusPill != null) {
            if (isVerified) {
                tvReportStatusPill.setText("🟢 Verified");
                tvReportStatusPill.setBackgroundResource(R.drawable.bg_pill_green);
                tvReportStatusPill.setTextColor(0xFF166534);
            } else {
                tvReportStatusPill.setText("🟡 Needs Review");
                tvReportStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvReportStatusPill.setTextColor(0xFF854D0E);
            }
        }

        if (btnCloseReport != null) {
            btnCloseReport.setOnClickListener(v -> dialog.dismiss());
        }

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        dialog.show();
    }
}
