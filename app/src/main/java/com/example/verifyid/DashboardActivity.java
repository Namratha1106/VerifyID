package com.example.verifyid;

import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DashboardActivity extends AppCompatActivity {

    private ScrollView dashboardScrollView;
    private TextView tvGreeting;
    private TextView tvNavHome;
    private TextView tvNavVerify;
    private TextView tvNavHistory;
    private TextView tvNavProfile;

    private SessionManager sessionManager;
    private DatabaseHelper databaseHelper;
    private ExecutorService ioExecutor;
    private Dialog activeReportDialog;

    private long activeUserId = -1L;
    private String userName = "User";

    private static class RecentDocItem {
        final DatabaseHelper.ScannedDocumentSummary summary;
        final int riskScore;

        RecentDocItem(DatabaseHelper.ScannedDocumentSummary summary, int riskScore) {
            this.summary = summary;
            this.riskScore = riskScore;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        sessionManager = new SessionManager(this);
        // Never allow Intent extras to bypass session authentication
        if (!ensureAuthenticated()) {
            return;
        }

        setContentView(R.layout.activity_dashboard);

        databaseHelper = DatabaseHelper.getInstance(this);
        ioExecutor = Executors.newSingleThreadExecutor();

        View dashboardContent = findViewById(R.id.dashboardContent);
        if (dashboardContent != null) {
            ViewCompat.setOnApplyWindowInsetsListener(dashboardContent, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int horizontal = (int) (20 * density);
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                int bottomInset = Math.max(systemBars.bottom, (int) (24 * density));
                v.setPadding(horizontal, topInset + (int) (12 * density), horizontal, bottomInset);
                return insets;
            });
        }

        dashboardScrollView = findViewById(R.id.dashboardScrollView);
        tvGreeting = findViewById(R.id.tvGreeting);

        TextView tvDate = findViewById(R.id.tvDate);
        if (tvDate != null) {
            String today = new SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.getDefault()).format(new Date());
            tvDate.setText(today);
        }

        refreshGreeting();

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

        Button btnContinueVerification = findViewById(R.id.btnContinueVerification);
        if (btnContinueVerification != null) {
            btnContinueVerification.setOnClickListener(v -> {
                Intent intent = new Intent(DashboardActivity.this, DocumentSelectActivity.class);
                startActivity(intent);
            });
        }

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
                Intent intent = new Intent(DashboardActivity.this, HistoryActivity.class);
                startActivity(intent);
            });
        }

        if (cardHelpGuide != null) {
            cardHelpGuide.setOnClickListener(v ->
                    Toast.makeText(
                            this,
                            "Verification Guide: Ensure clear lighting and all 4 corners visible.",
                            Toast.LENGTH_LONG
                    ).show()
            );
        }

        setupBottomNavigation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!ensureAuthenticated()) {
            return;
        }
        refreshGreeting();
        highlightBottomNavTab(0);
        loadRecentRealVerifications();
    }

    private boolean ensureAuthenticated() {
        if (sessionManager == null || !sessionManager.isLoggedIn() || sessionManager.getUserId() <= 0) {
            Intent intent = new Intent(DashboardActivity.this, AuthActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return false;
        }
        activeUserId = sessionManager.getUserId();
        String sessionName = sessionManager.getUserName();
        if (!TextUtils.isEmpty(sessionName) && !TextUtils.isEmpty(sessionName.trim())) {
            userName = sessionName.trim();
        } else {
            userName = "User";
        }
        return true;
    }

    private void refreshGreeting() {
        if (tvGreeting != null) {
            tvGreeting.setText("Hello, " + userName + " 👋");
        }
    }

    @SuppressWarnings("deprecation")
    private void loadRecentRealVerifications() {
        if (ioExecutor == null || ioExecutor.isShutdown() || databaseHelper == null) {
            return;
        }
        final long currentUserId = activeUserId;
        ioExecutor.execute(() -> {
            List<RecentDocItem> recent = new ArrayList<>();
            List<DatabaseHelper.ScannedDocumentSummary> allDocs = databaseHelper.getAllScannedDocuments();
            if (allDocs != null) {
                for (DatabaseHelper.ScannedDocumentSummary doc : allDocs) {
                    if (doc == null) continue;
                    DatabaseHelper.DocumentRecordModel ownedRecord =
                            databaseHelper.getDocumentById(doc.documentId, currentUserId);
                    if (ownedRecord != null) {
                        recent.add(new RecentDocItem(doc, ownedRecord.riskScore));
                        if (recent.size() >= 2) {
                            break;
                        }
                    }
                }
            }

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                ViewGroup slot1 = findViewById(R.id.itemPanCard);
                ViewGroup slot2 = findViewById(R.id.itemAadhaarCard);

                if (recent.isEmpty()) {
                    bindEmptyRecentSlot(slot1);
                    if (slot2 != null) slot2.setVisibility(View.GONE);
                    return;
                }

                bindDashboardRecentSlot(slot1, recent.get(0));
                if (recent.size() > 1) {
                    bindDashboardRecentSlot(slot2, recent.get(1));
                } else if (slot2 != null) {
                    slot2.setVisibility(View.GONE);
                }
            });
        });
    }

    private void bindEmptyRecentSlot(ViewGroup card) {
        if (card == null) return;
        card.setVisibility(View.VISIBLE);
        card.setOnClickListener(null);

        if (card.getChildCount() >= 2 && card.getChildAt(0) instanceof ViewGroup) {
            ViewGroup textContainer = (ViewGroup) card.getChildAt(0);
            if (textContainer.getChildCount() >= 2
                    && textContainer.getChildAt(0) instanceof TextView
                    && textContainer.getChildAt(1) instanceof TextView) {
                ((TextView) textContainer.getChildAt(0)).setText("No documents scanned yet");
                ((TextView) textContainer.getChildAt(1)).setText("Tap Verify above to scan your first document");
            }
            if (card.getChildAt(1) instanceof TextView) {
                TextView tvBadge = (TextView) card.getChildAt(1);
                tvBadge.setText("Empty");
                tvBadge.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvBadge.setTextColor(0xFF64748B);
            }
        }
    }

    private void bindDashboardRecentSlot(ViewGroup card, RecentDocItem item) {
        if (card == null || item == null || item.summary == null) return;
        DatabaseHelper.ScannedDocumentSummary doc = item.summary;
        card.setVisibility(View.VISIBLE);

        String docName = !TextUtils.isEmpty(doc.documentType) ? doc.documentType : "Identity Document";
        String rawStatus = !TextUtils.isEmpty(doc.verificationStatus) ? doc.verificationStatus.trim() : "PENDING";
        String date = !TextUtils.isEmpty(doc.uploadDate) ? doc.uploadDate : "";

        VerificationStatusHelper.UiStatus parsedStatus = VerificationStatusHelper.parse(rawStatus);
        String upperStatus = rawStatus.toUpperCase(Locale.ROOT);
        boolean isPending = parsedStatus != VerificationStatusHelper.UiStatus.ACCEPTED
                && parsedStatus != VerificationStatusHelper.UiStatus.MANUAL_REVIEW
                && (upperStatus.equals("PENDING") || upperStatus.startsWith("PENDING ") || upperStatus.startsWith("PENDING("));

        final String badgeLabel;
        final String dialogPillText;
        final int pillDrawable;
        final int pillTextColor;

        if (parsedStatus == VerificationStatusHelper.UiStatus.ACCEPTED) {
            badgeLabel = "Accepted";
            dialogPillText = "🟢 Accepted";
            pillDrawable = R.drawable.bg_pill_green;
            pillTextColor = 0xFF166534;
        } else if (parsedStatus == VerificationStatusHelper.UiStatus.MANUAL_REVIEW) {
            badgeLabel = "Review";
            dialogPillText = "🟡 Manual Review";
            pillDrawable = R.drawable.bg_pill_yellow;
            pillTextColor = 0xFF92400E;
        } else if (isPending) {
            badgeLabel = "Pending";
            dialogPillText = "⏳ Pending";
            pillDrawable = R.drawable.bg_pill_yellow;
            pillTextColor = 0xFF475569;
        } else {
            badgeLabel = "Rejected";
            dialogPillText = "🔴 Rejected";
            pillDrawable = R.drawable.bg_pill_yellow;
            pillTextColor = 0xFF991B1B;
        }

        if (card.getChildCount() >= 2 && card.getChildAt(0) instanceof ViewGroup) {
            ViewGroup textContainer = (ViewGroup) card.getChildAt(0);
            if (textContainer.getChildCount() >= 2
                    && textContainer.getChildAt(0) instanceof TextView
                    && textContainer.getChildAt(1) instanceof TextView) {
                ((TextView) textContainer.getChildAt(0)).setText(docName);
                String subtitle = (!TextUtils.isEmpty(doc.holderName) ? doc.holderName + " • " : "") + date;
                ((TextView) textContainer.getChildAt(1)).setText(subtitle);
            }
            if (card.getChildAt(1) instanceof TextView) {
                TextView tvBadge = (TextView) card.getChildAt(1);
                tvBadge.setText(badgeLabel);
                tvBadge.setBackgroundResource(pillDrawable);
                tvBadge.setTextColor(pillTextColor);
            }
        }

        int trustScore = item.riskScore >= 0
                ? Math.max(0, Math.min(100, 100 - item.riskScore))
                : -1;

        card.setOnClickListener(v -> showReportDialog(
                docName,
                rawStatus,
                dialogPillText,
                pillDrawable,
                pillTextColor,
                trustScore,
                date,
                "#DOC-" + doc.documentId
        ));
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
        int colorActive = ContextCompat.getColor(this, R.color.brand_blue);
        int colorInactive = ContextCompat.getColor(this, R.color.text_secondary);

        if (tvNavHome != null) tvNavHome.setTextColor(tabIndex == 0 ? colorActive : colorInactive);
        if (tvNavVerify != null) tvNavVerify.setTextColor(tabIndex == 1 ? colorActive : colorInactive);
        if (tvNavHistory != null) tvNavHistory.setTextColor(tabIndex == 2 ? colorActive : colorInactive);
        if (tvNavProfile != null) tvNavProfile.setTextColor(tabIndex == 3 ? colorActive : colorInactive);
    }

    private void showReportDialog(String docName, String statusDetail, String pillText,
                                  int pillDrawable, int pillColor, int trustScore,
                                  String date, String id) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (activeReportDialog != null && activeReportDialog.isShowing()) {
            activeReportDialog.dismiss();
        }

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
        if (tvReportDate != null) {
            String details = statusDetail + (!TextUtils.isEmpty(date) ? " • " + date : "") + " • ID: " + id;
            tvReportDate.setText(details);
        }
        if (tvReportScore != null) {
            tvReportScore.setText(trustScore >= 0 ? (trustScore + " / 100") : "Not scored");
        }
        if (pbReportScore != null) {
            pbReportScore.setProgress(Math.max(0, trustScore));
        }

        if (tvReportStatusPill != null) {
            tvReportStatusPill.setText(pillText);
            tvReportStatusPill.setBackgroundResource(pillDrawable);
            tvReportStatusPill.setTextColor(pillColor);
        }

        if (btnCloseReport != null) {
            btnCloseReport.setOnClickListener(v -> dialog.dismiss());
        }

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        activeReportDialog = dialog;
        dialog.show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (activeReportDialog != null && activeReportDialog.isShowing()) {
            activeReportDialog.dismiss();
        }
        activeReportDialog = null;
        if (ioExecutor != null && !ioExecutor.isShutdown()) {
            ioExecutor.shutdownNow();
        }
    }
}