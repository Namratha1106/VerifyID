package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class FaceVerificationActivity extends AppCompatActivity {

    private SessionManager sessionManager;
    private Button btnStartLiveness;

    private String docName = "Document";
    private long documentId = -1L;
    private String sessionId = "";
    private String imageUriStr = "";
    private boolean qrVerified = false;
    private boolean qrCryptoVerified = false;
    private String qrRawPayload = "";
    private boolean isDocumentValid = false;
    private String validationStatus = "REJECTED";
    private String validationReason = "";
    private String explanationJson = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        sessionManager = new SessionManager(this);
        if (!ensureAuthenticated()) {
            return;
        }

        Intent incoming = getIntent();
        if (incoming != null) {
            String extraDocName = incoming.getStringExtra("DOCUMENT_NAME");
            if (!TextUtils.isEmpty(extraDocName)) {
                docName = extraDocName;
            }
            documentId = incoming.getLongExtra("DOCUMENT_ID", -1L);
            String extraSessionId = incoming.getStringExtra("SESSION_ID");
            sessionId = extraSessionId != null ? extraSessionId : "";
            String extraImageUri = incoming.getStringExtra("IMAGE_URI");
            imageUriStr = extraImageUri != null ? extraImageUri : "";
            qrVerified = incoming.getBooleanExtra("QR_VERIFIED", false);
            qrCryptoVerified = incoming.getBooleanExtra("QR_CRYPTO_VERIFIED", false);
            String extraQrPayload = incoming.getStringExtra("QR_RAW_PAYLOAD");
            qrRawPayload = extraQrPayload != null ? extraQrPayload : "";
            isDocumentValid = incoming.getBooleanExtra("IS_DOCUMENT_VALID", false);
            String extraValidationStatus = incoming.getStringExtra("VALIDATION_STATUS");
            if (!TextUtils.isEmpty(extraValidationStatus)) {
                validationStatus = extraValidationStatus;
            }
            String extraValidationReason = incoming.getStringExtra("VALIDATION_REASON");
            validationReason = extraValidationReason != null ? extraValidationReason : "";
            String extraExpl = incoming.getStringExtra(VerificationExplainer.EXTRA_EXPLANATION_JSON);
            explanationJson = extraExpl != null ? extraExpl : "";
        }

        // Reject forged or stale cross-user document IDs
        if (documentId > 0) {
            DatabaseHelper dbHelper = DatabaseHelper.getInstance(this);
            if (dbHelper.getDocumentById(documentId, sessionManager.getUserId()) == null) {
                Toast.makeText(this, "Document not found for your account.", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
        }

        setContentView(R.layout.activity_face_verification);

        View faceContainer = findViewById(R.id.faceContainer);
        if (faceContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(faceContainer, (v, insets) -> {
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

        btnStartLiveness = findViewById(R.id.btnStartLiveness);
        if (btnStartLiveness != null) {
            btnStartLiveness.setOnClickListener(v -> {
                btnStartLiveness.setEnabled(false);
                Intent intent = new Intent(FaceVerificationActivity.this, LivenessCheckActivity.class);
                intent.putExtra("DOCUMENT_NAME", docName);
                intent.putExtra("DOCUMENT_ID", documentId);
                intent.putExtra("SESSION_ID", sessionId);
                intent.putExtra("IMAGE_URI", imageUriStr);
                intent.putExtra("QR_VERIFIED", qrVerified);
                intent.putExtra("QR_CRYPTO_VERIFIED", qrCryptoVerified);
                intent.putExtra("QR_RAW_PAYLOAD", qrRawPayload);
                intent.putExtra("IS_DOCUMENT_VALID", isDocumentValid);
                intent.putExtra("VALIDATION_STATUS", validationStatus);
                intent.putExtra("VALIDATION_REASON", validationReason);
                intent.putExtra(VerificationExplainer.EXTRA_EXPLANATION_JSON, explanationJson);
                startActivity(intent);
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!ensureAuthenticated()) {
            return;
        }
        if (btnStartLiveness != null) {
            btnStartLiveness.setEnabled(true);
        }
    }

    private boolean ensureAuthenticated() {
        if (sessionManager == null || !sessionManager.isLoggedIn() || sessionManager.getUserId() <= 0) {
            Intent intent = new Intent(FaceVerificationActivity.this, AuthActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return false;
        }
        return true;
    }
}
