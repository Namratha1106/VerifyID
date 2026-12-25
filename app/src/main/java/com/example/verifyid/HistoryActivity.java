package com.example.verifyid;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HistoryActivity extends AppCompatActivity {

    private SessionManager sessionManager;
    private DatabaseHelper dbHelper;
    private LinearLayout historyListLayout;
    private ExecutorService ioExecutor;
    private long activeUserId = -1L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        sessionManager = new SessionManager(this);
        if (!ensureAuthenticated()) {
            return;
        }

        setContentView(R.layout.activity_history);
        applyEdgeToEdgeInsets();

        dbHelper = DatabaseHelper.getInstance(this);
        ioExecutor = Executors.newSingleThreadExecutor();
        historyListLayout = findViewById(R.id.historyListLayout);

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!ensureAuthenticated()) {
            return;
        }
        populateRealDocuments();
    }

    private boolean ensureAuthenticated() {
        if (sessionManager == null || !sessionManager.isLoggedIn() || sessionManager.getUserId() <= 0) {
            Intent intent = new Intent(HistoryActivity.this, AuthActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return false;
        }
        activeUserId = sessionManager.getUserId();
        return true;
    }

    private void applyEdgeToEdgeInsets() {
        ViewGroup content = findViewById(android.R.id.content);
        if (content == null || content.getChildCount() == 0) {
            return;
        }
        View root = content.getChildAt(0);
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    baseLeft + systemBars.left,
                    baseTop + systemBars.top,
                    baseRight + systemBars.right,
                    baseBottom + systemBars.bottom
            );
            return insets;
        });
    }

    @SuppressWarnings("deprecation")
    private void populateRealDocuments() {
        if (historyListLayout == null || dbHelper == null || ioExecutor == null || ioExecutor.isShutdown()) {
            return;
        }
        final long currentUserId = activeUserId;
        ioExecutor.execute(() -> {
            List<DatabaseHelper.ScannedDocumentSummary> userDocs = new ArrayList<>();
            List<DatabaseHelper.ScannedDocumentSummary> allDocs = dbHelper.getAllScannedDocuments();
            if (allDocs != null) {
                for (DatabaseHelper.ScannedDocumentSummary doc : allDocs) {
                    if (doc != null && dbHelper.getDocumentById(doc.documentId, currentUserId) != null) {
                        userDocs.add(doc);
                    }
                }
            }

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || historyListLayout == null) {
                    return;
                }
                renderDocuments(userDocs, currentUserId);
            });
        });
    }

    private void renderDocuments(List<DatabaseHelper.ScannedDocumentSummary> docs, long currentUserId) {
        historyListLayout.removeAllViews();

        if (docs.isEmpty()) {
            TextView emptyView = new TextView(this);
            emptyView.setText("No scanned documents found yet.\nUpload or scan an ID document to see its verification status here.");
            emptyView.setTextColor(Color.parseColor("#64748B"));
            emptyView.setTextSize(14f);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(24, 80, 24, 40);
            historyListLayout.addView(emptyView);
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        for (DatabaseHelper.ScannedDocumentSummary doc : docs) {
            View card = inflater.inflate(R.layout.item_document_history, historyListLayout, false);

            TextView tvDocType = card.findViewById(R.id.tvHistoryDocType);
            TextView tvStatusBadge = card.findViewById(R.id.tvHistoryStatusBadge);
            TextView tvHolderName = card.findViewById(R.id.tvHistoryHolderName);
            TextView tvRemarks = card.findViewById(R.id.tvHistoryRemarks);
            TextView tvTimestamp = card.findViewById(R.id.tvHistoryTimestamp);
            ImageView ivDelete = card.findViewById(R.id.ivDeleteDocument);

            String docTitle = !TextUtils.isEmpty(doc.documentType) ? doc.documentType : "Identity Document";
            if (tvDocType != null) tvDocType.setText(docTitle);
            if (tvHolderName != null) {
                tvHolderName.setText(!TextUtils.isEmpty(doc.holderName)
                        ? "Holder: " + doc.holderName
                        : "Holder: Extracted via Scan");
            }
            if (tvTimestamp != null) {
                tvTimestamp.setText(!TextUtils.isEmpty(doc.uploadDate) ? doc.uploadDate : "");
            }

            String rawStatus = !TextUtils.isEmpty(doc.verificationStatus)
                    ? doc.verificationStatus.trim()
                    : "PENDING";
            VerificationStatusHelper.UiStatus parsedStatus = VerificationStatusHelper.parse(rawStatus);
            String upperStatus = rawStatus.toUpperCase(Locale.ROOT);
            boolean isPending = parsedStatus != VerificationStatusHelper.UiStatus.ACCEPTED
                    && parsedStatus != VerificationStatusHelper.UiStatus.MANUAL_REVIEW
                    && (upperStatus.equals("PENDING") || upperStatus.startsWith("PENDING ") || upperStatus.startsWith("PENDING("));

            if (parsedStatus == VerificationStatusHelper.UiStatus.ACCEPTED) {
                if (tvStatusBadge != null) {
                    tvStatusBadge.setText("✓ ACCEPTED");
                    tvStatusBadge.setTextColor(Color.parseColor("#166534"));
                    tvStatusBadge.setBackgroundColor(Color.parseColor("#DCFCE7"));
                }
                if (tvRemarks != null) {
                    tvRemarks.setText("Status: " + rawStatus);
                }
            } else if (parsedStatus == VerificationStatusHelper.UiStatus.MANUAL_REVIEW) {
                if (tvStatusBadge != null) {
                    tvStatusBadge.setText("⚠ MANUAL REVIEW");
                    tvStatusBadge.setTextColor(Color.parseColor("#92400E"));
                    tvStatusBadge.setBackgroundColor(Color.parseColor("#FEF3C7"));
                }
                if (tvRemarks != null) {
                    tvRemarks.setText("Review: " + rawStatus);
                }
            } else if (isPending) {
                if (tvStatusBadge != null) {
                    tvStatusBadge.setText("⏳ PENDING");
                    tvStatusBadge.setTextColor(Color.parseColor("#334155"));
                    tvStatusBadge.setBackgroundColor(Color.parseColor("#F1F5F9"));
                }
                if (tvRemarks != null) {
                    tvRemarks.setText("Status: Pending verification");
                }
            } else {
                if (tvStatusBadge != null) {
                    tvStatusBadge.setText("✕ REJECTED");
                    tvStatusBadge.setTextColor(Color.parseColor("#991B1B"));
                    tvStatusBadge.setBackgroundColor(Color.parseColor("#FEE2E2"));
                }
                if (tvRemarks != null) {
                    tvRemarks.setText("Reason: " + (!TextUtils.isEmpty(doc.verificationStatus)
                            ? doc.verificationStatus
                            : "Verification Failed"));
                }
            }

            if (ivDelete != null) {
                ivDelete.setOnClickListener(v -> new AlertDialog.Builder(this)
                        .setTitle("Delete Document")
                        .setMessage("Remove \"" + docTitle + "\" from your verification history?")
                        .setPositiveButton("Delete", (dialog, which) -> deleteOwnedDocument(doc.documentId, currentUserId))
                        .setNegativeButton("Cancel", null)
                        .show());
            }

            historyListLayout.addView(card);
        }
    }

    private void deleteOwnedDocument(long documentId, long currentUserId) {
        if (ioExecutor == null || ioExecutor.isShutdown() || dbHelper == null) {
            return;
        }
        ioExecutor.execute(() -> {
            boolean deleted = false;
            if (dbHelper.getDocumentById(documentId, currentUserId) != null) {
                deleted = dbHelper.deleteDocumentById(documentId);
            }
            final boolean didDelete = deleted;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (didDelete) {
                    Toast.makeText(this, "Document deleted", Toast.LENGTH_SHORT).show();
                    populateRealDocuments();
                } else {
                    Toast.makeText(this, "Could not delete document.", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ioExecutor != null && !ioExecutor.isShutdown()) {
            ioExecutor.shutdownNow();
        }
    }
}